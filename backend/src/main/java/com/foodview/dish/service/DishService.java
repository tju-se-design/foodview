package com.foodview.dish.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.api.PageResult;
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
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.List;

@Service
public class DishService {

    private static final String LISTED = DishDTO.ListingStatus.LISTED.name();
    private static final String OFF_SHELF = DishDTO.ListingStatus.OFF_SHELF.name();
    private static final String AVAILABLE = DishDTO.SupplyStatus.AVAILABLE.name();
    private static final String TRIAL_LIMITED = "TRIAL_LIMITED";
    private static final ZoneId SUPPLY_ZONE = ZoneId.of("Asia/Shanghai");

    private final StallDishMapper dishes;
    private final DishArchiveMapper archives;
    private final PriceHistoryMapper prices;
    private final ShopService shops;
    private final DataScopeChecker dataScope;
    private final Clock clock;

    @Autowired
    public DishService(StallDishMapper dishes, DishArchiveMapper archives, PriceHistoryMapper prices,
                       ShopService shops, DataScopeChecker dataScope) {
        this(dishes, archives, prices, shops, dataScope, Clock.system(SUPPLY_ZONE));
    }

    DishService(StallDishMapper dishes, DishArchiveMapper archives, PriceHistoryMapper prices,
                ShopService shops, DataScopeChecker dataScope, Clock clock) {
        this.dishes = dishes;
        this.archives = archives;
        this.prices = prices;
        this.shops = shops;
        this.dataScope = dataScope;
        this.clock = clock;
    }

    public PageResult<DishVO> search(DishDTO.SearchFilter filter, long page, long size) {
        if (filter.minPriceCents() != null && filter.maxPriceCents() != null
                && filter.minPriceCents() > filter.maxPriceCents()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "最低价格不能高于最高价格");
        }
        var request = new Page<DishVO>(page, size);
        var results = dishes.search(request, filter);
        return new PageResult<>(results, request.getTotal(), page, size);
    }

    public DishVO requireListed(Long id) {
        var dish = dishes.findPublicDish(id);
        if (dish == null) {
            throw new BizException(ErrorCode.DISH_NOT_FOUND);
        }
        return dish;
    }

    public DishVO requireReviewable(Long id, LocalDateTime now) {
        var dish = requireListed(id);
        var today = now.toLocalDate();
        var currentSupplyDay = supplyDay(dish.supplyStatus(), dish.limitedStartAt(), dish.limitedEndAt(), now);
        if (!today.equals(currentSupplyDay) && !today.equals(dish.lastSuppliedOn())) {
            throw new BizException(ErrorCode.CONFLICT, "菜品尚未供应或今日未供应，暂不能评价");
        }
        return dish;
    }

    public List<DishVO> listManagedStallDishes(Long operatorId, String jti, Long stallId) {
        var stall = shops.requireStall(stallId);
        dataScope.assertStallAccess(operatorId, jti, stallId, stall.canteenId());
        return dishes.listStallDishes(stallId);
    }

    public PageResult<DishVO.Archive> findArchives(Long operatorId, String jti, String keyword, long page, long size) {
        dataScope.requireActiveSession(operatorId, jti);
        var request = new Page<DishVO.Archive>(page, size);
        var records = archives.findActiveByName(request, keyword.strip());
        return new PageResult<>(records, request.getTotal(), page, size);
    }

    @Transactional
    public Long create(Long operatorId, String jti, Long stallId, DishDTO.Create dto) {
        var stall = shops.requireStall(stallId);
        dataScope.assertCanteenAccess(operatorId, jti, stall.canteenId());
        shops.lockActiveStall(stall.canteenId(), stall.id());
        var dish = new StallDishEntity();
        dish.setStallId(stallId);
        dish.setDishArchiveId(resolveArchive(dto));
        dish.setPriceCents(dto.priceCents().intValueExact());
        dish.setListingStatus(LISTED);
        dish.setSupplyStatus(AVAILABLE);
        dish.setLastSuppliedOn(LocalDate.now(clock));
        try {
            dishes.insert(dish);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.STALL_DISH_DUPLICATE);
        }
        shops.refreshPriceRange(stall.canteenId());
        return dish.getId();
    }

    @Transactional
    public void updateListing(Long operatorId, String jti, Long id, DishDTO.Listing dto) {
        var stall = shops.requireStall(requireStoredDish(id).getStallId());
        dataScope.assertCanteenAccess(operatorId, jti, stall.canteenId());
        shops.lockActiveStall(stall.canteenId(), stall.id());
        var dish = lockDish(id);
        String listingStatus = dto.listingStatus().name();
        if (listingStatus.equals(dish.getListingStatus())) {
            return;
        }
        requireRegular(dish);
        writeState(dish, listingStatus, LISTED.equals(listingStatus) ? AVAILABLE : OFF_SHELF, null, null);
        shops.refreshPriceRange(stall.canteenId());
    }

    @Transactional
    public void updateSupply(Long operatorId, String jti, Long id, DishDTO.Supply dto) {
        boolean limited = dto.supplyStatus() == DishDTO.SupplyStatus.REGULAR_LIMITED;
        if (limited && (dto.limitedStartAt() == null || dto.limitedEndAt() == null
                || !dto.limitedStartAt().isBefore(dto.limitedEndAt()))) {
            throw new BizException(ErrorCode.INVALID_SUPPLY_TIME_RANGE);
        }
        var stall = shops.requireStall(requireStoredDish(id).getStallId());
        dataScope.assertStallAccess(operatorId, jti, stall.id(), stall.canteenId());
        shops.lockActiveStall(stall.canteenId(), stall.id());
        var dish = lockDish(id);
        requireListedForWrite(dish);
        requireRegular(dish);
        writeState(dish, LISTED, dto.supplyStatus().name(),
                limited ? dto.limitedStartAt() : null, limited ? dto.limitedEndAt() : null);
    }

    @Transactional
    public void updatePrice(Long operatorId, String jti, Long id, DishDTO.Price dto) {
        var stall = shops.requireStall(requireStoredDish(id).getStallId());
        dataScope.assertStallAccess(operatorId, jti, stall.id(), stall.canteenId());
        shops.lockActiveStall(stall.canteenId(), stall.id());
        var dish = lockDish(id);
        requireListedForWrite(dish);
        int newPriceCents = dto.newPriceCents().intValueExact();
        if (newPriceCents == dish.getPriceCents()) {
            return;
        }
        dishes.update(Wrappers.<StallDishEntity>lambdaUpdate().eq(StallDishEntity::getId, id)
                .set(StallDishEntity::getPriceCents, newPriceCents)
                .setSql("version = version + 1"));
        var change = new PriceHistoryEntity();
        change.setStallDishId(id);
        change.setOldPriceCents(dish.getPriceCents());
        change.setNewPriceCents(newPriceCents);
        change.setOperatorId(operatorId);
        change.setChangedAt(LocalDateTime.now(clock));
        prices.insert(change);
        shops.refreshPriceRange(stall.canteenId());
    }

    private Long resolveArchive(DishDTO.Create dto) {
        if (dto.dishArchiveId() != null) {
            var existing = archives.selectById(dto.dishArchiveId());
            if (existing == null || !"ACTIVE".equals(existing.getStatus())) {
                throw new BizException(ErrorCode.DISH_NOT_FOUND);
            }
            return existing.getId();
        }
        if (dto.dishName() == null || dto.dishName().isBlank() || dto.category() == null || dto.category().isBlank()) {
            throw new BizException(ErrorCode.INVALID_PARAM, "新建档案须填写菜名和品类");
        }
        var archive = new DishArchiveEntity();
        archive.setDishName(dto.dishName().strip());
        archive.setCategory(dto.category().strip());
        archive.setDescription(dto.description() == null || dto.description().isBlank() ? null : dto.description().strip());
        archive.setStatus("ACTIVE");
        archives.insert(archive);
        return archive.getId();
    }

    private StallDishEntity requireStoredDish(Long id) {
        return requireDish(dishes.selectById(id));
    }

    private StallDishEntity lockDish(Long id) {
        return requireDish(dishes.findForUpdate(id));
    }

    private StallDishEntity requireDish(StallDishEntity dish) {
        if (dish == null) {
            throw new BizException(ErrorCode.DISH_NOT_FOUND);
        }
        return dish;
    }

    private void requireListedForWrite(StallDishEntity dish) {
        if (!LISTED.equals(dish.getListingStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "请先上架该菜品");
        }
    }

    private void requireRegular(StallDishEntity dish) {
        if (TRIAL_LIMITED.equals(dish.getSupplyStatus())) {
            throw new BizException(ErrorCode.CONFLICT, "请通过试供流程变更供应状态");
        }
    }

    public Long trialCanteen(Long id) {
        return shops.requireStall(requireStoredDish(id).getStallId()).canteenId();
    }

    // 由试供事务调用，返回锁定后的档案 ID，避免信任客户端传入的归属。
    @Transactional(propagation = Propagation.MANDATORY)
    public Long startTrialSupply(Long id, Long canteenId, LocalDateTime start, LocalDateTime end) {
        var stall = shops.requireStall(requireStoredDish(id).getStallId());
        if (!stall.canteenId().equals(canteenId)) {
            throw new BizException(ErrorCode.DATA_SCOPE_FORBIDDEN);
        }
        shops.lockActiveStall(canteenId, stall.id());
        var dish = lockDish(id);
        if (!stall.id().equals(dish.getStallId())) {
            throw new BizException(ErrorCode.CONFLICT);
        }
        if (TRIAL_LIMITED.equals(dish.getSupplyStatus())) {
            throw new BizException(ErrorCode.TRIAL_ALREADY_IN_PROGRESS);
        }
        var archive = archives.selectById(dish.getDishArchiveId());
        if (archive == null || !"ACTIVE".equals(archive.getStatus())) {
            throw new BizException(ErrorCode.DISH_NOT_FOUND);
        }
        if (!end.isAfter(LocalDateTime.now(clock))) {
            throw new BizException(ErrorCode.TRIAL_STATE_INVALID);
        }
        writeState(dish, LISTED, TRIAL_LIMITED, start, end);
        shops.refreshPriceRange(canteenId);
        return dish.getDishArchiveId();
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void finishTrialOffShelf(Long id, LocalDateTime start, LocalDateTime end) {
        // 停用档口仍须清理到期试供，不经普通在售校验。
        var canteenId = trialCanteen(id);
        shops.lockCanteen(canteenId);
        var dish = lockDish(id);
        if (OFF_SHELF.equals(dish.getListingStatus())) {
            return;
        }
        if (!TRIAL_LIMITED.equals(dish.getSupplyStatus()) || !start.equals(dish.getLimitedStartAt())
                || !end.equals(dish.getLimitedEndAt())) {
            throw new BizException(ErrorCode.CONFLICT, "试供时间窗已变更");
        }
        writeState(dish, OFF_SHELF, OFF_SHELF, null, null);
        shops.refreshPriceRange(canteenId);
    }

    private void writeState(StallDishEntity dish, String listingStatus, String supplyStatus,
                            LocalDateTime start, LocalDateTime end) {
        var now = LocalDateTime.now(clock);
        var previousSupplyDay = supplyDay(dish.getSupplyStatus(), dish.getLimitedStartAt(), dish.getLimitedEndAt(), now);
        var nextSupplyDay = supplyDay(supplyStatus, start, end, now);
        var lastSuppliedOn = later(later(dish.getLastSuppliedOn(), previousSupplyDay), nextSupplyDay);
        dishes.update(Wrappers.<StallDishEntity>lambdaUpdate().eq(StallDishEntity::getId, dish.getId())
                .set(StallDishEntity::getLastSuppliedOn, lastSuppliedOn)
                .set(StallDishEntity::getListingStatus, listingStatus)
                .set(StallDishEntity::getSupplyStatus, supplyStatus)
                .set(StallDishEntity::getLimitedStartAt, start)
                .set(StallDishEntity::getLimitedEndAt, end)
                .setSql("version = version + 1"));
    }

    private static LocalDate supplyDay(String status, LocalDateTime start, LocalDateTime end, LocalDateTime now) {
        if (AVAILABLE.equals(status)) {
            return now.toLocalDate();
        }
        if (!("REGULAR_LIMITED".equals(status) || TRIAL_LIMITED.equals(status)) || start == null || end == null
                || start.isAfter(now)) {
            return null;
        }
        // An end at midnight belongs to the previous service day, even when processed later.
        return (now.isBefore(end) ? now : end.minusNanos(1)).toLocalDate();
    }

    private static LocalDate later(LocalDate first, LocalDate second) {
        return first == null || (second != null && second.isAfter(first)) ? second : first;
    }
}
