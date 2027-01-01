package com.foodview.dish.controller;

import com.foodview.account.security.SecurityConfig;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.api.PageResult;
import com.foodview.common.exception.BizException;
import com.foodview.common.exception.GlobalExceptionHandler;
import com.foodview.dish.dto.DishDTO;
import com.foodview.dish.service.DishService;
import com.foodview.dish.vo.DishVO;
import com.foodview.feedback.service.ReviewSummaryService;
import com.foodview.feedback.vo.ReviewVO;
import com.foodview.shop.controller.ShopController;
import com.foodview.shop.service.ShopService;
import com.foodview.shop.vo.ShopVO;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.webmvc.test.autoconfigure.WebMvcTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.jwt;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@WebMvcTest({DishController.class, ShopController.class})
@Import({SecurityConfig.class, GlobalExceptionHandler.class})
@TestPropertySource(properties = "foodview.jwt.secret=dish-slice-test-key-long-enough-for-hs256")
class DishControllerTest {

    @Autowired
    private MockMvc mvc;

    @MockitoBean
    private DishService dishes;

    @MockitoBean
    private ShopService shops;

    @MockitoBean
    private ReviewSummaryService summaries;

    @Test
    void canteenOverviewAndDetailArePublic() throws Exception {
        var canteen = new ShopVO.Canteen(3L, "学苑食堂", "校园东区", null, null, 1500, 1650, "OPEN", 2L);
        var stall = new ShopVO.Stall(7L, 3L, "砂锅", "二楼", null, "ACTIVE");
        when(shops.listCanteens()).thenReturn(List.of(canteen));
        when(shops.getCanteen(3L)).thenReturn(new ShopVO.CanteenDetail(canteen, List.of(stall),
                List.of(new ShopVO.CategoryCount("米饭", 2L)), List.of(new ShopVO.PriceBand(1500L, 1999L, 2L))));

        mvc.perform(get("/canteens"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].name").value("学苑食堂"))
                .andExpect(jsonPath("$.data[0].minPriceCents").value(1500));
        mvc.perform(get("/canteens/3"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canteen.location").value("校园东区"))
                .andExpect(jsonPath("$.data.stalls[0].floorLocation").value("二楼"))
                .andExpect(jsonPath("$.data.categories[0].count").value(2))
                .andExpect(jsonPath("$.data.priceBands[0].maxPriceCents").value(1999));
    }

    @Test
    void anonymousSearchReturnsPageAndRejectsBlankKeyword() throws Exception {
        var dish = new DishVO(11L, 10L, 7L, 3L, "黄焖鸡", "米饭", null,
                "学苑食堂", "砂锅", "二楼", 1500, "AVAILABLE", "LISTED", null, null, null);
        var filter = new DishDTO.SearchFilter("黄焖鸡", null, null, null, null, DishDTO.SearchSort.RELEVANCE);
        when(dishes.search(filter, 1, 20)).thenReturn(new PageResult<>(List.of(dish), 1, 1, 20));

        mvc.perform(get("/dishes/search").param("keyword", "黄焖鸡"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].stallDishId").value(11))
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/dishes/search").param("keyword", " "))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void priceFiltersAndSortReachTheSearchService() throws Exception {
        var filter = new DishDTO.SearchFilter("盖饭", 3L, null, 1200, 1600, DishDTO.SearchSort.PRICE_ASC);
        when(dishes.search(filter, 1, 20)).thenReturn(new PageResult<>(List.of(), 0, 1, 20));

        mvc.perform(get("/dishes/search").param("keyword", "盖饭").param("canteenId", "3")
                        .param("minPriceCents", "1200").param("maxPriceCents", "1600").param("sort", "PRICE_ASC"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(0));

        mvc.perform(get("/dishes/search").param("keyword", "盖饭").param("maxPriceCents", "-1"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
    }

    @Test
    void detailAndSearchComposeArchiveScoresWithoutChangingTheDishContract() throws Exception {
        var first = new DishVO(11L, 10L, 7L, 3L, "黄焖鸡", "米饭", null,
                "学苑食堂", "砂锅", "二楼", 1500, "AVAILABLE", "LISTED", null, null, null);
        var second = new DishVO(12L, 10L, 8L, 3L, "黄焖鸡", "米饭", null,
                "学苑食堂", "盖饭", "一楼", 1600, "SOLD_OUT", "LISTED", null, null, null);
        var scores = new ReviewVO.Scores(new BigDecimal("4.5"), new BigDecimal("3"),
                new BigDecimal("2"), new BigDecimal("5"), new BigDecimal("1"));
        when(dishes.requireListed(11L)).thenReturn(first);
        when(summaries.summarizeArchive(10L)).thenReturn(scores);
        mvc.perform(get("/stall-dishes/11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stallDishId").value(11))
                .andExpect(jsonPath("$.data.dish").doesNotExist())
                .andExpect(jsonPath("$.data.lastSuppliedOn").doesNotExist())
                .andExpect(jsonPath("$.data.avgScores.taste").value(4.5))
                .andExpect(jsonPath("$.data.avgScores.hygiene").value(1));

        var filter = new DishDTO.SearchFilter("黄焖鸡", null, null, null, null, DishDTO.SearchSort.RELEVANCE);
        when(dishes.search(filter, 1, 20)).thenReturn(new PageResult<>(List.of(first, second), 2, 1, 20));
        when(summaries.summarizeArchives(List.of(10L))).thenReturn(Map.of(10L, scores));
        mvc.perform(get("/dishes/search").param("keyword", "黄焖鸡"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.records[0].avgScores.price").value(3))
                .andExpect(jsonPath("$.data.records[1].avgScores.portion").value(2))
                .andExpect(jsonPath("$.data.total").value(2));
        verify(summaries).summarizeArchives(List.of(10L));
    }

    @Test
    void unratedDetailKeepsAnExplicitNullScore() throws Exception {
        when(dishes.requireListed(11L)).thenReturn(new DishVO(11L, 10L, 7L, 3L, "黄焖鸡", "米饭", null,
                "学苑食堂", "砂锅", "二楼", 1500, "AVAILABLE", "LISTED", null, null, null));
        mvc.perform(get("/stall-dishes/11"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stallDishId").value(11))
                .andExpect(jsonPath("$.data.avgScores").value(org.hamcrest.Matchers.nullValue()));
    }

    @Test
    void downlistedDishReturns404ToVisitor() throws Exception {
        when(dishes.requireListed(11L)).thenThrow(new BizException(ErrorCode.DISH_NOT_FOUND));

        mvc.perform(get("/stall-dishes/11"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.code").value(2003));
    }

    @Test
    void limitedSupplyAcceptsTheDualClientDateFormatAndReturnsItsBusinessError() throws Exception {
        var staff = jwt().jwt(token -> token.subject("5").jti("session"))
                .authorities(new SimpleGrantedAuthority("ROLE_STALL_STAFF"));
        var start = LocalDateTime.of(2026, 12, 26, 11, 0);
        var end = start.plusHours(2);
        String body = """
                {"supplyStatus":"REGULAR_LIMITED","limitedStartAt":"2026-12-26 11:00:00",
                 "limitedEndAt":"2026-12-26 13:00:00"}
                """;

        mvc.perform(post("/staff/stall-dishes/11/supply")
                        .contentType(MediaType.APPLICATION_JSON).content(body).with(staff))
                .andExpect(status().isOk());
        verify(dishes).updateSupply(5L, "session", 11L, new DishDTO.Supply(DishDTO.SupplyStatus.REGULAR_LIMITED, start, end));

        var reversed = new DishDTO.Supply(DishDTO.SupplyStatus.REGULAR_LIMITED, start, start.minusHours(1));
        doThrow(new BizException(ErrorCode.INVALID_SUPPLY_TIME_RANGE))
                .when(dishes).updateSupply(5L, "session", 11L, reversed);
        mvc.perform(post("/staff/stall-dishes/11/supply")
                        .contentType(MediaType.APPLICATION_JSON).content(body.replace("13:00:00", "10:00:00")).with(staff))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(2005));
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PATCH"})
    void rejectsNonLeapDatesBeforeWriting(String method) throws Exception {
        var staff = jwt().jwt(token -> token.subject("5").jti("session"))
                .authorities(new SimpleGrantedAuthority("ROLE_STALL_STAFF"));
        String body = """
                {"supplyStatus":"REGULAR_LIMITED","limitedStartAt":"2027-02-29 11:00:00",
                 "limitedEndAt":"2027-02-29 13:00:00"}
                """;

        mvc.perform(request(HttpMethod.valueOf(method), "/staff/stall-dishes/11/supply")
                        .contentType(MediaType.APPLICATION_JSON).content(body).with(staff))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(400));
        verifyNoInteractions(dishes);
    }

    @ParameterizedTest
    @ValueSource(strings = {"POST", "PATCH"})
    void acceptsARealLeapDayWithoutChangingTheTimes(String method) throws Exception {
        var staff = jwt().jwt(token -> token.subject("5").jti("session"))
                .authorities(new SimpleGrantedAuthority("ROLE_STALL_STAFF"));
        String body = """
                {"supplyStatus":"REGULAR_LIMITED","limitedStartAt":"2028-02-29 11:00:00",
                 "limitedEndAt":"2028-02-29 13:00:00"}
                """;

        mvc.perform(request(HttpMethod.valueOf(method), "/staff/stall-dishes/11/supply")
                        .contentType(MediaType.APPLICATION_JSON).content(body).with(staff))
                .andExpect(status().isOk());

        verify(dishes).updateSupply(5L, "session", 11L, new DishDTO.Supply(DishDTO.SupplyStatus.REGULAR_LIMITED,
                LocalDateTime.of(2028, 2, 29, 11, 0), LocalDateTime.of(2028, 2, 29, 13, 0)));
    }

    @Test
    void priceWriteSupportsPostAndPatchAndRequiresStaffRole() throws Exception {
        String body = "{\"newPriceCents\":1650}";
        var staff = jwt().jwt(token -> token.subject("5").jti("session"))
                .authorities(new SimpleGrantedAuthority("ROLE_STALL_STAFF"));

        mvc.perform(post("/staff/stall-dishes/11/price").contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isUnauthorized());
        mvc.perform(post("/staff/stall-dishes/11/price").contentType(MediaType.APPLICATION_JSON).content(body)
                        .with(jwt().authorities(new SimpleGrantedAuthority("ROLE_STUDENT"))))
                .andExpect(status().isForbidden());
        mvc.perform(post("/staff/stall-dishes/11/price").contentType(MediaType.APPLICATION_JSON).content(body).with(staff))
                .andExpect(status().isOk());
        mvc.perform(patch("/staff/stall-dishes/11/price").contentType(MediaType.APPLICATION_JSON).content(body).with(staff))
                .andExpect(status().isOk());

        mvc.perform(post("/staff/stall-dishes/11/price").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"newPriceCents\":1650.5}").with(staff))
                .andExpect(status().isBadRequest());

        doThrow(new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN)).when(dishes)
                .updatePrice(5L, "session", 11L, new DishDTO.Price(BigDecimal.valueOf(1650)));
        mvc.perform(post("/staff/stall-dishes/11/price").contentType(MediaType.APPLICATION_JSON).content(body).with(staff))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.code").value(1006));
    }
}
