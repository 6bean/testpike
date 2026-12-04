-- Roam close-list section for the smart-exploration help chapter .
-- The session detail page gained a visible anomaly close list with two write
-- doors (raise defect drafts / convert one anomaly to a regression case), so
-- the chapter moves in the same batch (R61: behaviour and chapter together).
-- Idempotent on replay: the guard predicate matches only rows that do not
-- carry the new section yet, so a second run changes nothing.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = body_md || chr(10) || $hroam$## 漫游异常处置（会话详情页新增区）
目标型漫游跑完后，会话详情页的「漫游异常处置」区会把这一路发现的问题逐条列出来：编号、异常类型（控制台报错 / 网络异常 / 布局异常 / 死链 / 未收录行为）、所在页面、处置状态、证据摘要和发现时间。默认每页紧凑展示，异常多时整表可上下滚动核对。

- 怎么发起处置：未处置的异常条数大于 0 时，区右上角的「生成缺陷草案」可点，确认后系统为每一条未处置异常各建一份缺陷草案——草案不会自动落库，需要到「缺陷管理」逐条确认。想单独处理某一条，点该行右侧的「转回归用例」，确认后生成一条回归用例，进入待评审队列，不绕质量门。
- 处置后清单会怎样：被建过草案或用过的异常行状态变为「已建草案」，仍留在清单里可回看，不会凭空消失；重复点击「生成缺陷草案」只会处理仍是「未处置」的行，已处置的不会二次建单。
- 没有漫游记录的会话看到什么：详情页会显示「该会话没有漫游记录；在「自主探索」发起漫游后，异常清单会出现在这里」，这不是报错——普通逐步探索会话不产生漫游台账，属正常状态。
- 找不到按钮：两个处置动作需要「自主探索」的操作权限（项目负责人或测试角色）。权限不足时按钮不出现，可让项目管理员在「成员与角色」里授予。
$hroam$::text,
    updated_at = now()
WHERE domain_code = 'Z'
  AND title = '智能探索：找出还没测到的角落'
  AND body_md NOT LIKE '%漫游异常处置%';

-- Second replay clause (idempotent): the anomaly-kind display name avoids the
-- ledger metaphor, so any database that applied an earlier draft of this
-- section within the same cycle converges to the shipped wording; a fresh
-- install already carries it, making this a no-op.
UPDATE tp_help_doc
SET body_md = replace(body_md, '台账外行为', '未收录行为'),
    updated_at = now()
WHERE domain_code = 'Z'
  AND body_md LIKE '%台账外行为%';
