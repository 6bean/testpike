-- Migration V767: the run-history help chapter gains the target-comparison
-- section, so the new side-by-side reading door and its help text ship in one
-- batch (R61: a feature ships with its chapter).
-- Idempotent: each UPDATE matches a heading that only exists before the first
-- application; a second run changes nothing.
--
-- Flyway is not wired in this project: apply manually to the target database,
-- then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(
        body_md,
        '## 常见问题',
        $v767z$## 目标对比：把同一套考卷下的多个被测目标摆在一起看
同一套考卷常常要评好几个目标（不同的生成配置、不同的外部系统）。逐个打开报告来回对照既慢又容易记混，「目标对比」把同一评测集版本下每个目标最近一次已完成的运行摆进一张表。
- 入口：在评测运行的筛选区右侧点「目标对比」，弹窗里先选评测集版本（下拉里标注了题目数），再点「加载对比」。
- 一个目标一行，取它最近一次已完成的运行；还在跑或已经失败的运行不会被拿来充数，所以某一行迟迟不出现，通常是它还没有跑完过。
- 表里给出每个目标的平均分、通过率、累计 token、单样本成本，以及它当时用的裁判标准；列宽放不下的长名字会给出完整提示，不用去猜省略号后面是什么。
- 评分标准不一致时：若这些运行用的不是同一个裁判标准版本，弹窗顶部会亮出黄色提示条，点名是哪两个目标、各自用的是哪个版本，并提示先把各目标的运行统一到同一评分标准版本再对比。这时表里的分数不能横着比。
- 单样本成本显示「未计价」＝这套部署还没有配单价，不是算出来 0；配好单价后重新加载即可看到金额。
- 一个已完成运行都没有时，弹窗直接写明「该版本还没有已完成的运行」，并指回本页发起评测，而不是给你一张空表。

$v767z$ || '## 常见问题'
      ),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'Y'
  AND sort_no = 3
  AND lang = 'zh'
  AND body_md NOT LIKE '%目标对比：把同一套考卷下的多个被测目标摆在一起看%';

UPDATE tp_help_doc
SET body_md = replace(
        body_md,
        '## Common questions',
        $v767e$## Comparing targets on one exam paper
One exam paper is often evaluated against several targets (different generation configs, different external systems). Opening the reports one by one is slow and easy to mix up, so the target comparison dialog puts the newest completed run of every target under the same evaluation-set version into a single table.
- Entry: click "Target comparison" on the right side of the filter area on the evaluation runs page. Pick the evaluation-set version (the dropdown names the number of samples), then click "Load comparison".
- One row per target, taken from that target's newest completed run. Runs that are still in progress or have failed never stand in for it, so a row that does not show up yet usually means that target has not finished a run.
- Each row shows the average score, pass rate, total tokens, cost per sample and the rubric the run used. Long names that do not fit the column width show in full on hover, so you never have to guess what the ellipsis hides.
- When the rulers differ: if those runs did not use the same rubric version, a yellow notice appears at the top of the dialog, naming both targets and the version each one used, and telling you to align them on one rubric version before comparing. The scores in that state must not be read side by side.
- A cost cell that says "not priced" means this deployment has no unit price configured — it is not a computed zero. Configure the price and reload the comparison to see the amount.
- With no completed run at all, the dialog says so plainly and points you back to this page to start an evaluation instead of handing you an empty table.

$v767e$ || '## Common questions'
      ),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'Y'
  AND sort_no = 3
  AND lang = 'en'
  AND body_md NOT LIKE '%Comparing targets on one exam paper%';
