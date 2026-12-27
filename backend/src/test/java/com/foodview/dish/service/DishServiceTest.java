package com.foodview.dish.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisXMLMapperBuilder;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.dish.dto.DishDTO;
import com.foodview.dish.entity.DishArchiveEntity;
import com.foodview.dish.entity.PriceHistoryEntity;
import com.foodview.dish.entity.StallDishEntity;
import com.foodview.dish.mapper.DishArchiveMapper;
import com.foodview.dish.mapper.PriceHistoryMapper;
import com.foodview.dish.mapper.StallDishMapper;
import com.foodview.dish.vo.DishVO;
import com.foodview.shop.service.ShopService;
import com.foodview.shop.vo.ShopVO;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DuplicateKeyException;

import java.io.IOException;
import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

class DishServiceTest {

    private static final MybatisConfiguration MAPPERS = new MybatisConfiguration();

    private final StallDishMapper dishes = mock(StallDishMapper.class);
    private final DishArchiveMapper archives = mock(DishArchiveMapper.class);
    private final PriceHistoryMapper prices = mock(PriceHistoryMapper.class);
    private final ShopService shops = mock(ShopService.class);
    private final DataScopeChecker dataScope = mock(DataScopeChecker.class);
    private final DishService service = new DishService(dishes, archives, prices, shops, dataScope);

    @BeforeAll
    static void loadMapperMetadata() throws IOException {
        for (String path : List.of("mapper/StallDishMapper.xml", "mapper/DishArchiveMapper.xml")) {
            try (var xml = DishServiceTest.class.getClassLoader().getResourceAsStream(path)) {
                new MybatisXMLMapperBuilder(xml, MAPPERS, path, MAPPERS.getSqlFragments()).parse();
            }
        }
    }

    @Test
    void priceSortKeepsSoldOutResultsBehindAvailableResults() {
        var filter = new DishDTO.SearchFilter("盖饭", null, null, 1200, 1600, DishDTO.SearchSort.PRICE_ASC);
        var statement = MAPPERS.getMappedStatement(StallDishMapper.class.getName() + ".search");
        String sql = statement.getBoundSql(Map.of("filter", filter)).getSql().replaceAll("\\s+", " ");

        assertTrue(sql.contains("AND sd.price_cents >= ? AND sd.price_cents <= ?"));
        assertTrue(sql.contains("CASE WHEN sd.supply_status = 'SOLD_OUT' THEN 1 ELSE 0 END, sd.price_cents ASC,"));
    }

    @Test
    void archiveSearchRanksExactMatchesBeforeNameAndId() {
        var statement = MAPPERS.getMappedStatement(DishArchiveMapper.class.getName() + ".findActiveByName");
        var sql = statement.getBoundSql(Map.of("keyword", "盖饭")).getSql().replaceAll("\\s+", " ");

        assertTrue(sql.contains("WHERE status = 'ACTIVE' AND LOCATE(?, dish_name) > 0"));
        assertTrue(sql.contains("ORDER BY CASE WHEN dish_name = ? THEN 0 ELSE 1 END, dish_name, id"));
    }

    @Test
    void archiveSearchReturnsTheRequestedPageAndTotal() {
        var archive = new DishVO.Archive(42L, "咖喱盖饭", "米饭");
        when(archives.findActiveByName(any(), eq("盖饭"))).thenAnswer(invocation -> {
            Page<?> page = invocation.getArgument(0);
            assertEquals(2, page.getCurrent());
            assertEquals(20, page.getSize());
            page.setTotal(21);
            return List.of(archive);
        });

        var result = service.findArchives(5L, "session", " 盖饭 ", 2, 20);

        verify(dataScope).requireActiveSession(5L, "session");
        assertEquals(List.of(archive), result.records());
        assertEquals(21, result.total());
        assertEquals(2, result.page());
        assertEquals(20, result.size());
    }

    @Test
    void reversedPriceRangeIsRejectedBeforeQuerying() {
        var filter = new DishDTO.SearchFilter("盖饭", null, null, 1600, 1200, DishDTO.SearchSort.RELEVANCE);

        var error = assertThrows(BizException.class, () -> service.search(filter, 1, 20));

        assertEquals(ErrorCode.INVALID_PARAM, error.getErrorCode());
        verifyNoInteractions(dishes);
    }

    @Test
    void priceChangeUsesLockedPriceAndRefreshesTheSameCanteen() {
        prepareDish(1400, 1500);

        service.updatePrice(5L, "session", 11L, new DishDTO.Price(BigDecimal.valueOf(1650)));

        var history = ArgumentCaptor.forClass(PriceHistoryEntity.class);
        var sequence = inOrder(dataScope, shops, dishes, prices);
        sequence.verify(dataScope).assertStallAccess(5L, "session", 7L, 3L);
        sequence.verify(shops).lockActiveStall(3L, 7L);
        sequence.verify(dishes).findForUpdate(11L);
        sequence.verify(dishes).update(any());
        sequence.verify(prices).insert(history.capture());
        sequence.verify(shops).refreshPriceRange(3L);
        assertEquals(11L, history.getValue().getStallDishId());
        assertEquals(1500, history.getValue().getOldPriceCents());
        assertEquals(1650, history.getValue().getNewPriceCents());
        assertEquals(5L, history.getValue().getOperatorId());
    }

    @Test
    void priceRetryDoesNotAppendHistory() {
        prepareDish(1500, 1650);

        service.updatePrice(5L, "session", 11L, new DishDTO.Price(BigDecimal.valueOf(1650)));

        verify(dishes, never()).update(any());
        verify(shops, never()).refreshPriceRange(3L);
        verifyNoInteractions(prices);
    }

    @Test
    void crossStallRequestDoesNotAcquireBusinessLocksOrWritePrice() {
        prepareDish(1500, 1500);
        doThrow(new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN))
                .when(dataScope).assertStallAccess(9L, "session", 7L, 3L);

        var error = assertThrows(BizException.class,
                () -> service.updatePrice(9L, "session", 11L, new DishDTO.Price(BigDecimal.valueOf(1650))));

        assertEquals(ErrorCode.DATA_SCOPE_FORBIDDEN, error.getErrorCode());
        verify(shops, never()).lockActiveStall(3L, 7L);
        verify(dishes, never()).update(any());
        verifyNoInteractions(prices);
    }

    @Test
    void regularLimitedWindowMustEndAfterItStarts() {
        prepareDish(1500, 1500);
        var noon = LocalDateTime.of(2026, 12, 29, 12, 0);

        var error = assertThrows(BizException.class, () -> service.updateSupply(5L, "session", 11L,
                new DishDTO.Supply(DishDTO.SupplyStatus.REGULAR_LIMITED, noon, noon)));

        assertEquals(ErrorCode.INVALID_SUPPLY_TIME_RANGE, error.getErrorCode());
        verify(dishes, never()).update(any());
    }

    @Test
    void disabledStallBlocksAllDishWritesBeforeMutatingAnything() {
        prepareDish(1500, 1500);
        doThrow(new BizException(ErrorCode.FORBIDDEN)).when(shops).lockActiveStall(3L, 7L);

        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BizException.class,
                () -> service.updatePrice(5L, "session", 11L, new DishDTO.Price(BigDecimal.valueOf(1650))))
                .getErrorCode());
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BizException.class,
                () -> service.updateSupply(5L, "session", 11L,
                        new DishDTO.Supply(DishDTO.SupplyStatus.SOLD_OUT, null, null)))
                .getErrorCode());
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BizException.class,
                () -> service.updateListing(6L, "session", 11L,
                        new DishDTO.Listing(DishDTO.ListingStatus.OFF_SHELF)))
                .getErrorCode());
        assertEquals(ErrorCode.FORBIDDEN, assertThrows(BizException.class,
                () -> service.create(6L, "session", 7L,
                        new DishDTO.Create(null, "盖饭", "米饭", null, BigDecimal.valueOf(1500))))
                .getErrorCode());

        verify(dishes, never()).findForUpdate(11L);
        verify(dishes, never()).update(any());
        verify(dishes, never()).insert(any(StallDishEntity.class));
        verify(shops, never()).refreshPriceRange(3L);
        verifyNoInteractions(archives, prices);
    }

    @Test
    void duplicateArchiveBindingReturnsConflict() {
        var archive = new DishArchiveEntity();
        archive.setId(10L);
        archive.setStatus("ACTIVE");
        when(archives.selectById(10L)).thenReturn(archive);
        when(shops.requireStall(7L)).thenReturn(stall());
        when(dishes.insert(any(StallDishEntity.class))).thenThrow(new DuplicateKeyException("duplicate"));

        var error = assertThrows(BizException.class, () -> service.create(5L, "session", 7L,
                new DishDTO.Create(10L, null, null, null, BigDecimal.valueOf(1500))));

        assertEquals(ErrorCode.STALL_DISH_DUPLICATE, error.getErrorCode());
        verify(shops, never()).refreshPriceRange(3L);
    }

    private void prepareDish(int observedPrice, int lockedPrice) {
        when(dishes.selectById(11L)).thenReturn(dish(observedPrice));
        when(dishes.findForUpdate(11L)).thenReturn(dish(lockedPrice));
        when(shops.requireStall(7L)).thenReturn(stall());
    }

    private static ShopVO.Stall stall() {
        return new ShopVO.Stall(7L, 3L, "砂锅", "二楼", null, "ACTIVE");
    }

    private static StallDishEntity dish(int price) {
        var dish = new StallDishEntity();
        dish.setId(11L);
        dish.setStallId(7L);
        dish.setPriceCents(price);
        dish.setListingStatus("LISTED");
        dish.setSupplyStatus("AVAILABLE");
        return dish;
    }
}
