-- Migration V799: the AI case-generation chapter (domain A) gains a
-- prototype-conformance subsection in both languages, closing the leftover
-- note on (the feature shipped; the chapter never described it).
-- The section is inserted before the FAQ block so the chapter skeleton
-- order stays intact. Idempotent: the WHERE guard matches a phrase that
-- only exists before the first application, so a replay changes nothing.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh
-- (regeneration belongs to the main chain as the single writer).

UPDATE tp_help_doc
SET body_md = replace(
      body_md,
      '## 常见问题',
      $zhseg$## 原型符合性核对：把原型图与实测页面对到元素级

当需求点已挂原型图、且用例步骤访问的页面已有确认过的页面元素实测映射时，生成过程会自动带上「原型符合性核对原料」，按三类差异逐页比对：组件清单（仅原型侧有的组件＝核对被测页面是否缺失该组件，仅实测侧有的元素＝核对页面是否超出原型范围）、字段校验提示（必填、格式、取值范围这类写在原型卡上的提示）、导航（只核对页面可达性——实测侧暂无逐页导航边账，原料段会如实写明这一点）。偏差点名到具体元素名称（照抄实测称呼，不改写），产出的核对类用例带「原型符合性」标签，与普通用例走同一条评审流，不需要单独的处理动作。

需求挂了原型图但访问页面还没有实测映射时，生成不会被拦下：系统改为写入一段「原型符合性核对暂缺实测映射」指引，点名去「页面元素库」查看已有锚点账，或在环境档案行点「测绘」发起整站测绘；实测确认后这段指引自动转为差异原料，在此之前不会为这些页面编造任何符合性差异结论。

相关四个参数在「系统设置 → 配置管理」搜索 ai.gen.prototype-conformance 可见：enabled（默认开；关闭后不再产出该类原料与用例，保存后立即生效）、top-cards（每个需求点参与比对的原型图张数，取置信度最高的前若干张，默认 3，区间 1-10）、max-rows（每页读取的已确认实测元素行数上限，默认 40，区间 1-200；超上限的页面按未匹配处理并给补测绘指引）、max-chars（原料注入的字符预算，默认 1600，区间 200-8000；超预算的页面整段不注入，不会被截半，原料段会注明被截断的页数）。

## 常见问题$zhseg$),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'A' AND lang = 'zh'
  AND body_md NOT LIKE '%原型符合性核对：%'; -- no-cjk-keep: idempotency marker is the new section title

UPDATE tp_help_doc
SET body_md = replace(
      body_md,
      '## Frequently asked questions',
      $enseg$## Prototype conformance: comparing prototype images with the measured page

When a requirement point has prototype images linked and the pages its steps visit already have confirmed measured element mappings, generation automatically attaches a prototype-conformance material block and compares the two sides page by page across three families: component lists (a component only in the prototype means the live page may be missing it; an element only in the measurement means the page may go beyond the prototype), field-validation notes (required, format and range hints recorded on the prototype cards), and navigation (only page reachability is checked - per-page navigation edges are not tracked on the measured side, and the block states this). Each deviation names the concrete element (the measured label is copied verbatim), and the resulting check cases carry a prototype-conformance tag and go through the same review flow as ordinary cases - no separate handling step.

When images are linked but the visited pages have no measured mapping yet, generation is not blocked: the system writes a "no measured mapping yet" guidance block instead, pointing you to the page element ledger for existing anchors or to the "Survey" action on the environment profile row to run a full-site survey. Once the survey results are confirmed, the guidance turns into diff material automatically; until then no conformance conclusion is invented for those pages.

Four settings control the feature - search ai.gen.prototype-conformance in System Settings -> Config Management: enabled (on by default; turning it off stops producing the material block and these cases, effective immediately on save), top-cards (images compared per requirement point, highest-confidence first, default 3, range 1-10), max-rows (confirmed measured element rows read per page, default 40, range 1-200; a page over the cap is treated as unmatched and gets the survey guidance) and max-chars (character budget for the injected material, default 1600, range 200-8000; an over-budget page drops whole and is never cut in half, and the block reports how many pages were dropped).

## Frequently asked questions$enseg$),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'A' AND lang = 'en'
  AND body_md NOT LIKE '%Prototype conformance: comparing%';
