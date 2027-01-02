-- 食见（FoodView）v0.1 基础演示种子数据
-- 仅用于本地开发 / 演示 / 联调环境，严禁在生产库执行。
-- 前提：Flyway 已迁移至 V5.1（包含 V2、V3、V4、V5、V5_1）。
-- 可重复导入：按依赖顺序清理业务表后重建固定 ID 的合成数据，不触碰 flyway_schema_history。
-- 所有账号、昵称与菜品内容均为合成脱敏数据，不含真实个人信息。
-- 内部账号统一密码：DevPass#2026（与 dev profile 的 dev-login 默认密码一致）。
-- 导入后既有会话会失效（user_session 被清空），需重新登录。

SET NAMES utf8mb4;
SET TIME_ZONE = '+08:00';

DELETE FROM content_report;
DELETE FROM ticket_supervision;
DELETE FROM ticket_log;
DELETE FROM feedback_ticket;
DELETE FROM review_image;
DELETE FROM review;
DELETE FROM trial_feedback;
DELETE FROM trial_supply;
DELETE FROM proposal_vote;
DELETE FROM dish_proposal;
DELETE FROM want_vote;
DELETE FROM price_history;
DELETE FROM stall_dish;
DELETE FROM dish_archive;
DELETE FROM stall;
DELETE FROM canteen;
DELETE FROM notification;
DELETE FROM user_session;
DELETE FROM account;

-- 1. 两个食堂、四个档口：覆盖跨食堂同名菜品与跨档口权限边界
INSERT INTO canteen (id, name, location, open_hours, description, min_price_cents, max_price_cents, status) VALUES
    (1, '一食堂（求真）', '校园北区一层', '06:30-20:30', '家常菜与面点窗口', 900, 1800, 'OPEN'),
    (2, '二食堂（明理）', '校园南区二层', '07:00-21:00', '家常菜与特色风味窗口', 1350, 1750, 'OPEN');

INSERT INTO stall (id, canteen_id, name, floor_location, open_hours, status) VALUES
    (1, 1, '家常菜窗', '一层 A 区', '06:30-20:30', 'ACTIVE'),
    (2, 1, '面点窗', '一层 B 区', '06:30-19:30', 'ACTIVE'),
    (3, 2, '家常菜窗', '二层 A 区', '07:00-21:00', 'ACTIVE'),
    (4, 2, '特色风味窗', '二层 C 区', '10:00-21:00', 'ACTIVE');

-- 2. 合成账号：学生 openid 与实际登录入口对齐，内部账号用户名对齐 AuthService.DEV_SEEDS
--    student_demo 走 dev-login(mockAccountKey=student_demo) -> dev_mock_student_demo
--    student_lin / student_zhou 走微信 stub(code=student_lin / student_zhou) -> dev_openid_<code>
--    stall_demo 绑定 1 号食堂 1 号档；stall_demo_2 绑定 2 号食堂 3 号档，便于演示跨档口 403
INSERT INTO account (
    id, account_type, role, wechat_openid, username, password_hash,
    must_change_password, nickname, bound_canteen_id, bound_stall_id, status
) VALUES
    (1, 'STUDENT', 'STUDENT', 'dev_mock_student_demo', NULL, NULL, 0, '食客同学', NULL, NULL, 'ACTIVE'),
    (2, 'STUDENT', 'STUDENT', 'dev_openid_student_lin', NULL, NULL, 0, '林同学（合成）', NULL, NULL, 'ACTIVE'),
    (3, 'STUDENT', 'STUDENT', 'dev_openid_student_zhou', NULL, NULL, 0, '周同学（合成）', NULL, NULL, 'ACTIVE'),
    (4, 'INTERNAL', 'OPERATOR', NULL, 'operator_demo', '$2a$10$r19onC2/LLSVXWnMvjtqZOZQy32zldnMKCEl1R4D14diklBd/v0L6', 0, '平台运营', NULL, NULL, 'ACTIVE'),
    (5, 'INTERNAL', 'CANTEEN_ADMIN', NULL, 'canteen_admin_demo', '$2a$10$r19onC2/LLSVXWnMvjtqZOZQy32zldnMKCEl1R4D14diklBd/v0L6', 0, '一食堂管理员', 1, NULL, 'ACTIVE'),
    (6, 'INTERNAL', 'STALL_STAFF', NULL, 'stall_demo', '$2a$10$r19onC2/LLSVXWnMvjtqZOZQy32zldnMKCEl1R4D14diklBd/v0L6', 0, '一食堂家常菜窗员工', 1, 1, 'ACTIVE'),
    (7, 'INTERNAL', 'STALL_STAFF', NULL, 'stall_demo_2', '$2a$10$r19onC2/LLSVXWnMvjtqZOZQy32zldnMKCEl1R4D14diklBd/v0L6', 0, '二食堂家常菜窗员工', 2, 3, 'ACTIVE'),
    (8, 'INTERNAL', 'SCHOOL_ADMIN', NULL, 'school_admin_demo', '$2a$10$r19onC2/LLSVXWnMvjtqZOZQy32zldnMKCEl1R4D14diklBd/v0L6', 0, '校方督办管理员', NULL, NULL, 'ACTIVE');

-- 3. 菜品档案：archive 1「番茄炒蛋」由两个食堂的档口共用，演示跨食堂同名与统一汇总
INSERT INTO dish_archive (id, dish_name, category, description, status, merged_into_id) VALUES
    (1, '番茄炒蛋', '家常菜', '跨食堂同名菜品，共用同一菜品档案', 'ACTIVE', NULL),
    (2, '红烧肉', '家常菜', '两食堂均供应的家常菜', 'ACTIVE', NULL),
    (3, '葱油拌面', '面食', '限时供应面点', 'ACTIVE', NULL),
    (4, '麻辣香锅', '风味', '已下架的风味菜品', 'ACTIVE', NULL);

-- 4. 档口菜品：覆盖在售、当日售罄、跨日售罄、限时、下架五种供应/上架状态
--    last_supplied_on 对齐 #50 的评价资格判据：当日有售可评，昨日售罄拒评
INSERT INTO stall_dish (
    id, stall_id, dish_archive_id, price_cents, supply_status, listing_status,
    limited_start_at, limited_end_at, version, last_supplied_on
) VALUES
    (1, 1, 1, 1200, 'AVAILABLE', 'LISTED', NULL, NULL, 0, CURDATE()),
    (2, 1, 2, 1800, 'SOLD_OUT', 'LISTED', NULL, NULL, 0, CURDATE()),
    (3, 3, 1, 1350, 'SOLD_OUT', 'LISTED', NULL, NULL, 0, CURDATE() - INTERVAL 1 DAY),
    (4, 2, 3, 900, 'REGULAR_LIMITED', 'LISTED',
        NOW() - INTERVAL 1 HOUR, NOW() + INTERVAL 5 HOUR, 0, CURDATE()),
    (5, 4, 4, 2200, 'OFF_SHELF', 'OFF_SHELF', NULL, NULL, 0, NULL),
    (6, 3, 2, 1750, 'AVAILABLE', 'LISTED', NULL, NULL, 0, CURDATE());

INSERT INTO price_history (id, stall_dish_id, old_price_cents, new_price_cents, operator_id, changed_at) VALUES
    (1, 1, 1100, 1200, 6, NOW() - INTERVAL 2 DAY),
    (2, 2, 1700, 1800, 6, NOW() - INTERVAL 1 DAY);

-- 5. 评价与问题工单：review 1 归属周同学，为 student_demo 保留档口 1 番茄炒蛋的首评演示组合；
--    review 2 由林同学提交并同步建单，用于演示受理、回复与督办
INSERT INTO review (
    id, student_id, stall_dish_id, dish_archive_id, review_date,
    taste_score, price_score, portion_score, supply_score, hygiene_score,
    content, problem_types, is_edited, visibility_status
) VALUES
    (1, 3, 1, 1, CURDATE(), 5, 4, 5, 4, 5, '口味不错，出餐很快', JSON_ARRAY(), 0, 'VISIBLE'),
    (2, 2, 1, 1, CURDATE(), 3, 3, 2, 4, 4, '分量偏少，价格略高',
        JSON_ARRAY('PORTION_LESS', 'PRICE_ABNORMAL'), 0, 'VISIBLE');

INSERT INTO feedback_ticket (
    id, review_id, stall_dish_id, stall_id, canteen_id, author_id,
    problem_types, status, handler_id, submitted_at, accepted_at,
    first_replied_at, closed_at, reply_content, reject_reason,
    is_escalated, version
) VALUES
    (1, 2, 1, 1, 1, 2, JSON_ARRAY('PORTION_LESS', 'PRICE_ABNORMAL'),
        'PENDING', NULL, NOW() - INTERVAL 2 HOUR, NULL,
        NULL, NULL, NULL, NULL, 0, 0);

INSERT INTO ticket_log (id, ticket_id, from_status, to_status, operator_id, public_note, internal_remark) VALUES
    (1, 1, NULL, 'PENDING', NULL, '已收到反馈，等待档口受理', NULL);

-- 6. 举报与想尝票：演示运营待审队列及按 dish_archive 去重汇总
INSERT INTO content_report (id, review_id, reporter_id, report_type, report_desc, audit_status) VALUES
    (1, 2, 3, 'FALSE_INFO', '示例举报，待运营复核', 'PENDING');

INSERT INTO want_vote (id, student_id, dish_archive_id) VALUES
    (1, 1, 1),
    (2, 2, 1),
    (3, 3, 2);
