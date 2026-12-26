package com.foodview.shop.service;

import com.baomidou.mybatisplus.core.MybatisConfiguration;
import com.baomidou.mybatisplus.core.MybatisXMLMapperBuilder;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.shop.dto.StallDTO;
import com.foodview.shop.entity.StallEntity;
import com.foodview.shop.mapper.CanteenMapper;
import com.foodview.shop.mapper.StallMapper;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class ShopServiceTest {

    private static final MybatisConfiguration MAPPERS = new MybatisConfiguration();

    @BeforeAll
    static void loadMapperMetadata() throws IOException {
        MAPPERS.addMapper(StallMapper.class);
        String path = "mapper/CanteenMapper.xml";
        try (var xml = ShopServiceTest.class.getClassLoader().getResourceAsStream(path)) {
            new MybatisXMLMapperBuilder(xml, MAPPERS, path, MAPPERS.getSqlFragments()).parse();
        }
    }

    @Test
    void priceBandsGroupByBothSelectedBounds() {
        var statement = MAPPERS.getMappedStatement(CanteenMapper.class.getName() + ".countByPriceBand");
        var sql = statement.getBoundSql(Map.of("canteenId", 3L)).getSql().replaceAll("\\s+", " ");

        assertTrue(sql.contains("GROUP BY min_price_cents, max_price_cents ORDER BY min_price_cents"));
    }

    @Test
    void disablingStallChecksOwnershipAndRefreshesItsCanteenPriceRange() {
        var canteens = mock(CanteenMapper.class);
        var stalls = mock(StallMapper.class);
        var scope = mock(DataScopeChecker.class);
        var service = new ShopService(canteens, stalls, scope);
        var stall = new StallEntity();
        stall.setId(7L);
        stall.setCanteenId(3L);
        when(stalls.selectById(7L)).thenReturn(stall);
        when(canteens.lockById(3L)).thenReturn(3L);

        var result = service.updateStall(5L, "session", 7L,
                new StallDTO.Update(" 砂锅 ", "二楼", " ", StallDTO.Status.INACTIVE));

        var sequence = inOrder(scope, canteens, stalls);
        sequence.verify(scope).assertCanteenAccess(5L, "session", 3L);
        sequence.verify(canteens).lockById(3L);
        sequence.verify(stalls).update(any());
        sequence.verify(canteens).refreshPriceRange(3L);
        assertEquals("砂锅", result.name());
        assertEquals("INACTIVE", result.status());
        assertNull(result.openHours());
    }
}
