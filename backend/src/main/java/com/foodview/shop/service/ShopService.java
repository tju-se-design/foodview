package com.foodview.shop.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.shop.dto.StallDTO;
import com.foodview.shop.entity.StallEntity;
import com.foodview.shop.mapper.CanteenMapper;
import com.foodview.shop.mapper.StallMapper;
import com.foodview.shop.vo.ShopVO;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ShopService {

    private final CanteenMapper canteens;
    private final StallMapper stalls;
    private final DataScopeChecker dataScope;

    public ShopService(CanteenMapper canteens, StallMapper stalls, DataScopeChecker dataScope) {
        this.canteens = canteens;
        this.stalls = stalls;
        this.dataScope = dataScope;
    }

    public List<ShopVO.Canteen> listCanteens() {
        return canteens.findCanteens(null);
    }

    @Transactional(readOnly = true)
    public ShopVO.CanteenDetail getCanteen(Long id) {
        var canteen = canteens.findCanteens(id).stream().findFirst()
                .orElseThrow(() -> new BizException(ErrorCode.CANTEEN_NOT_FOUND));
        var activeStalls = stalls.selectList(Wrappers.<StallEntity>lambdaQuery()
                .eq(StallEntity::getCanteenId, id)
                .eq(StallEntity::getStatus, StallDTO.Status.ACTIVE.name())
                .orderByAsc(StallEntity::getId)).stream().map(ShopVO.Stall::from).toList();
        return new ShopVO.CanteenDetail(canteen, activeStalls,
                canteens.countByCategory(id), canteens.countByPriceBand(id));
    }

    public List<ShopVO.Stall> listManagedStalls(Long operatorId, String jti, Long canteenId) {
        dataScope.assertCanteenAccess(operatorId, jti, canteenId);
        return stalls.selectList(Wrappers.<StallEntity>lambdaQuery()
                .eq(StallEntity::getCanteenId, canteenId)
                .orderByAsc(StallEntity::getId)).stream().map(ShopVO.Stall::from).toList();
    }

    public ShopVO.Stall requireStall(Long id) {
        var stall = stalls.selectById(id);
        if (stall == null) {
            throw new BizException(ErrorCode.STALL_NOT_FOUND);
        }
        return ShopVO.Stall.from(stall);
    }

    public void lockCanteen(Long canteenId) {
        // Serialize writes that can change the same canteen's cached price range.
        if (canteens.lockById(canteenId) == null) {
            throw new BizException(ErrorCode.CANTEEN_NOT_FOUND);
        }
    }

    public void lockActiveStall(Long canteenId, Long stallId) {
        lockCanteen(canteenId);
        // A locking read observes a concurrent disable even after an earlier consistent read.
        var status = stalls.findStatusForUpdate(stallId);
        if (status == null) {
            throw new BizException(ErrorCode.STALL_NOT_FOUND);
        }
        if (!StallDTO.Status.ACTIVE.name().equals(status)) {
            throw new BizException(ErrorCode.FORBIDDEN, "档口已停用，请由食堂管理员重新启用后再维护菜品");
        }
    }

    public void refreshPriceRange(Long canteenId) {
        canteens.refreshPriceRange(canteenId);
    }

    @Transactional
    public ShopVO.Stall createStall(Long operatorId, String jti, StallDTO.Create dto) {
        dataScope.assertCanteenAccess(operatorId, jti, dto.canteenId());
        lockCanteen(dto.canteenId());
        var stall = new StallEntity();
        stall.setCanteenId(dto.canteenId());
        stall.setName(dto.name().strip());
        stall.setFloorLocation(optionalText(dto.floorLocation()));
        stall.setOpenHours(optionalText(dto.openHours()));
        stall.setStatus(StallDTO.Status.ACTIVE.name());
        try {
            stalls.insert(stall);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.CONFLICT, "该食堂已存在同名档口");
        }
        return ShopVO.Stall.from(stall);
    }

    @Transactional
    public ShopVO.Stall updateStall(Long operatorId, String jti, Long id, StallDTO.Update dto) {
        var stall = requireStall(id);
        dataScope.assertCanteenAccess(operatorId, jti, stall.canteenId());
        lockCanteen(stall.canteenId());
        String name = dto.name().strip();
        String location = optionalText(dto.floorLocation());
        String hours = optionalText(dto.openHours());
        String status = dto.status().name();
        try {
            stalls.update(Wrappers.<StallEntity>lambdaUpdate()
                    .eq(StallEntity::getId, id)
                    .set(StallEntity::getName, name)
                    .set(StallEntity::getFloorLocation, location)
                    .set(StallEntity::getOpenHours, hours)
                    .set(StallEntity::getStatus, status));
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.CONFLICT, "该食堂已存在同名档口");
        }
        refreshPriceRange(stall.canteenId());
        return new ShopVO.Stall(id, stall.canteenId(), name, location, hours, status);
    }

    private static String optionalText(String text) {
        return text == null || text.isBlank() ? null : text.strip();
    }
}
