package com.foodview.shop.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisXMLMapperBuilder;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.shop.dto.StallDTO;
import com.foodview.shop.entity.StallEntity;
import com.foodview.shop.mapper.CanteenMapper;
import com.foodview.shop.mapper.StallMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.io.IOException;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShopServiceTest {

    private static final MybatisConfiguration MAPPERS = new MybatisConfiguration();

    @BeforeAll
    static void loadMapperMetadata() throws IOException {
        for (String path : List.of("mapper/CanteenMapper.xml", "mapper/StallMapper.xml")) {
            try (var xml = ShopServiceTest.class.getClassLoader().getResourceAsStream(path)) {
                new MybatisXMLMapperBuilder(xml, MAPPERS, path, MAPPERS.getSqlFragments()).parse();
            }
        }
    }

    @Test
    void priceBandsGroupByBothSelectedBounds() {
        var statement = MAPPERS.getMappedStatement(CanteenMapper.class.getName() + ".countByPriceBand");
        var sql = statement.getBoundSql(Map.of("canteenId", 3L)).getSql().replaceAll("\\s+", " ");

        assertTrue(sql.contains("GROUP BY min_price_cents, max_price_cents ORDER BY min_price_cents"));
    }

    @Test
    void dishWritesCheckTheLockedStallStatusAfterLockingItsCanteen() {
        var canteens = mock(CanteenMapper.class);
        var stalls = mock(StallMapper.class);
        var service = new ShopService(canteens, stalls, mock(DataScopeChecker.class));
        when(canteens.lockById(3L)).thenReturn(3L);
        when(stalls.findStatusForUpdate(7L)).thenReturn("INACTIVE");

        var error = assertThrows(BizException.class, () -> service.lockActiveStall(3L, 7L));

        var sequence = inOrder(canteens, stalls);
        sequence.verify(canteens).lockById(3L);
        sequence.verify(stalls).findStatusForUpdate(7L);
        assertEquals(ErrorCode.FORBIDDEN, error.getErrorCode());

        when(stalls.findStatusForUpdate(7L)).thenReturn("ACTIVE");
        service.lockActiveStall(3L, 7L);
    }

    @ParameterizedTest
    @EnumSource(StallDTO.Status.class)
    void changingStallStatusChecksOwnershipAndRefreshesItsCanteenPriceRange(StallDTO.Status status) {
        var canteens = mock(CanteenMapper.class);
        var stalls = mock(StallMapper.class);
        var scope = mock(DataScopeChecker.class);
        var service = new ShopService(canteens, stalls, scope);
        var stall = new StallEntity();
        stall.setId(7L);
        stall.setCanteenId(3L);
        stall.setStatus(status == StallDTO.Status.ACTIVE ? "INACTIVE" : "ACTIVE");
        when(stalls.selectById(7L)).thenReturn(stall);
        when(canteens.lockById(3L)).thenReturn(3L);

        var result = service.updateStall(5L, "session", 7L,
                new StallDTO.Update(" 砂锅 ", "二楼", " ", status));

        var sequence = inOrder(scope, canteens, stalls);
        sequence.verify(scope).assertCanteenAccess(5L, "session", 3L);
        sequence.verify(canteens).lockById(3L);
        sequence.verify(stalls).update(any());
        sequence.verify(canteens).refreshPriceRange(3L);
        assertEquals("砂锅", result.name());
        assertEquals(status.name(), result.status());
        assertNull(result.openHours());
    }
}
