package com.foodview.cocreation.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.baomidou.mybatisplus.extension.plugins.pagination.Page;
import com.foodview.account.enums.AccountRole;
import com.foodview.account.security.DataScopeChecker;
import com.foodview.cocreation.dto.ProposalCreateDTO;
import com.foodview.cocreation.entity.DishProposalEntity;
import com.foodview.cocreation.entity.ProposalVoteEntity;
import com.foodview.cocreation.mapper.DishProposalMapper;
import com.foodview.cocreation.mapper.ProposalVoteMapper;
import com.foodview.cocreation.vo.ProposalVO;
import com.foodview.common.api.ErrorCode;
import com.foodview.common.api.PageResult;
import com.foodview.common.exception.BizException;
import com.foodview.dish.service.DishService;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.BadSqlGrammarException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

@Service
public class ProposalService {
    public enum Sort { LATEST, VOTES }

    private final DishProposalMapper proposals;
    private final ProposalVoteMapper votes;
    private final DataScopeChecker scope;
    private final JdbcClient jdbc;
    private final DishService dishes;

    public ProposalService(DishProposalMapper proposals, ProposalVoteMapper votes,
                           DataScopeChecker scope, JdbcClient jdbc, DishService dishes) {
        this.proposals = proposals;
        this.votes = votes;
        this.scope = scope;
        this.jdbc = jdbc;
        this.dishes = dishes;
    }

    // 仅提示同名档案，匹配时不写建议，也不替学生投票。
    public List<ProposalVO.Match> matches(long userId, String jti, String proposedName) {
        requireStudent(userId, jti);
        var name = text(proposedName, 64);
        return dishes.findArchives(userId, jti, name, 1, 5).records().stream()
                .filter(archive -> name.equals(archive.dishName()))
                .map(archive -> new ProposalVO.Match(archive.id(), archive.dishName(), archive.category()))
                .toList();
    }

    @Transactional
    public Long submit(long userId, String jti, ProposalCreateDTO dto) {
        requireStudent(userId, jti);
        var row = new DishProposalEntity();
        row.setStudentId(userId);
        row.setProposedName(text(dto.proposedName(), 64));
        row.setDescription(text(dto.description(), 500));
        if (dto.expectedStallId() != null) {
            requireActiveStall(dto.expectedStallId());
            row.setExpectedStallId(dto.expectedStallId());
        }
        proposals.insert(row);
        return row.getId();
    }

    private String text(String raw, int max) {
        String value = raw.strip();
        if (value.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0x85)
                || value.codePointCount(0, value.length()) > max) {
            throw new BizException(ErrorCode.INVALID_PARAM, "请填写有效内容，最多 " + max + " 个字符");
        }
        return value;
    }

    private void requireActiveStall(long id) {
        try {
            if (jdbc.sql("SELECT id FROM stall WHERE id = ? AND status = 'ACTIVE' FOR SHARE")
                    .param(id).query(Long.class).optional().isEmpty()) {
                throw new BizException(ErrorCode.INVALID_PARAM, "期望档口不存在或已停用");
            }
        } catch (BadSqlGrammarException ex) {
            if (ex.getSQLException().getErrorCode() == 1146) {
                throw new BizException(ErrorCode.NOT_IMPLEMENTED, "档口数据尚未就绪，可暂不指定档口");
            }
            throw ex;
        }
    }

    @Transactional(readOnly = true)
    public PageResult<ProposalVO> list(Long userId, String jti, long page, long size, Sort sort) {
        Long viewer = userId != null && isStudent(userId, jti) ? userId : null;
        var request = new Page<ProposalVO>(page, size);
        var rows = votes.approved(request, viewer, sort == Sort.VOTES);
        return new PageResult<>(rows, request.getTotal(), page, size);
    }

    @Transactional
    public void vote(long userId, String jti, long id) {
        checkVote(userId, jti, id);
        var vote = new ProposalVoteEntity();
        vote.setProposalId(id);
        vote.setStudentId(userId);
        try {
            votes.insert(vote);
        } catch (DuplicateKeyException ex) {
            throw new BizException(ErrorCode.CONFLICT, "已投过这条新品建议");
        }
    }

    @Transactional
    public void withdraw(long userId, String jti, long id) {
        checkVote(userId, jti, id);
        int removed = votes.delete(Wrappers.<ProposalVoteEntity>lambdaQuery()
                .eq(ProposalVoteEntity::getProposalId, id)
                .eq(ProposalVoteEntity::getStudentId, userId));
        if (removed == 0) {
            throw new BizException(ErrorCode.NOT_FOUND, "未投过这条新品建议");
        }
    }

    private void checkVote(long userId, String jti, long id) {
        requireStudent(userId, jti);
        String status = votes.lockStatus(id);
        if (status == null) throw new BizException(ErrorCode.NOT_FOUND);
        if (!"APPROVED".equals(status)) throw new BizException(ErrorCode.PROPOSAL_NOT_APPROVED);
    }

    private boolean isStudent(long userId, String jti) {
        return AccountRole.STUDENT.name().equals(scope.requireActiveSession(userId, jti).getRole());
    }

    private void requireStudent(long userId, String jti) {
        if (!isStudent(userId, jti)) throw new BizException(ErrorCode.FORBIDDEN);
    }
}
