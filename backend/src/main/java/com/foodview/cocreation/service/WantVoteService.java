package com.foodview.cocreation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.cocreation.entity.WantVoteEntity;
import com.foodview.cocreation.mapper.WantVoteMapper;
import com.foodview.cocreation.vo.WantVoteVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.exception.BizException;
import com.foodview.dish.service.DishArchiveAccess;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class WantVoteService {
    private final DataScopeChecker scope;
    private final DishArchiveAccess archives;
    private final WantVoteMapper votes;

    public WantVoteService(DataScopeChecker scope, DishArchiveAccess archives, WantVoteMapper votes) {
        this.scope = scope;
        this.archives = archives;
        this.votes = votes;
    }

    @Transactional(readOnly = true)
    public WantVoteVO summary(long archiveId, Long userId, String jti) {
        Long studentId = null;
        if (userId != null && isStudent(userId, jti)) {
            studentId = userId;
        }
        archives.requireActive(archiveId);
        return votes.summary(archiveId, studentId);
    }

    // 等待档案锁后，统计必须能看到前一个事务已提交的票。
    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WantVoteVO vote(long archiveId, long studentId, String jti) {
        prepareWrite(archiveId, studentId, jti);
        var vote = new WantVoteEntity();
        vote.setDishArchiveId(archiveId);
        vote.setStudentId(studentId);
        try {
            votes.insert(vote);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.WANT_VOTE_ALREADY_EXISTS);
        }
        return votes.summary(archiveId, studentId);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public WantVoteVO withdraw(long archiveId, long studentId, String jti) {
        prepareWrite(archiveId, studentId, jti);
        int deleted = votes.delete(Wrappers.<WantVoteEntity>lambdaQuery()
                .eq(WantVoteEntity::getStudentId, studentId)
                .eq(WantVoteEntity::getDishArchiveId, archiveId));
        if (deleted == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "尚未投想尝票");
        }
        return votes.summary(archiveId, studentId);
    }

    private boolean isStudent(long userId, String jti) {
        return AccountRole.STUDENT.name().equals(scope.requireActiveSession(userId, jti).getRole());
    }

    private void prepareWrite(long archiveId, long studentId, String jti) {
        if (!isStudent(studentId, jti)) {
            throw new BizException(ErrorCode.FORBIDDEN);
        }
        archives.lockActive(archiveId);
    }
}
