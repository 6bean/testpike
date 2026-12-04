-- Migration V780: the requirement-generation help chapter gains the
-- one-click gap fill section (zh) and its English twins, so the fill count
-- wording, the continue-fill entry and the per-batch cap travel with the
-- behaviour shipped in the same batch.
-- Both language tracks are updated in one migration so the pair check stays
-- green; the zh guard matches a heading that only exists before the first
-- application, and the en updates are guarded by their own heading text.
-- Idempotent: a second run matches no guard and changes nothing.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(
        body_md,
        '## 常见问题',
        $mgzh$## 一键填入需求点：条数口径与续填
「用例管理」页的批量生成区有「一键填入需求点列表」按钮：它把本项目还没有关联用例的需求点，直接铺成待生成的输入行，省去一条条手工录入。点下去当帧就出现加载态和计数进度行「正在填入 3/200 条…」，输入行按帧分批插入，条目再多界面也不会僵住。

- 回执给两个数字：填入完成后提示「已填入 200 条；本项目未覆盖需求点共 640 条」。前一个数是本批实际铺进列表的行数，后一个数是项目里未覆盖需求点的总数；两个数不一致，就说明还有一部分没进本批。
- 继续填入：回执旁边出现「继续填入（剩余 440 条）」，点它把下一批追加到列表尾部，已经铺好的行不会被清掉。
- 单批上限：一次最多铺到单批上限；到顶时提示「已到单批上限 X 条；提交本批后可再次填入剩余需求点」——先提交这一批，回到本页再点一次即可接着填。
- 覆盖确认：列表里已有手工输入的内容时，点一键填入会先问「覆盖当前需求点列表？」，确认才替换，取消则原样保留。
- 填入内容：每行是需求点标题，带验收标准的在下一行附「验收标准：…」，与手工输入走同一条生成通道。
- 失败处理：提示「继续填入失败，未新增任何行」时不会只加一半，稍后重试即可，也可以在需求点列表里手工补充。

$mgzh$ || '## 常见问题'
      ),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'A'
  AND sort_no = 1
  AND lang = 'zh'
  AND body_md NOT LIKE '%一键填入需求点：条数口径与续填%';

UPDATE tp_help_doc
SET body_md = replace(
        body_md,
        '## Frequently asked questions',
        $mgen$## One-click fill of the uncovered requirement points
The batch generation area on the Cases page carries a "Fill them into the list" button. It turns this project's requirement points that no case covers yet into ready-to-generate input rows, so you do not type them one by one. The click shows its loading state and a counted progress line ("Filling 3/200…") in the same frame, and rows are appended in frame chunks so a long list never freezes the page.

- The receipt names two numbers: "Filled 200 rows; 640 requirement points in this project have no covering case". The first is how many rows this fill put in the list, the second is the project total; a difference between them means part of the list is still outside this batch.
- Continue filling: a "Continue filling (N left)" button appears beside the receipt; it appends the next batch to the end of the list and keeps the rows already there.
- Per-batch cap: one fill stops at the per-batch row limit and says "Reached the per-batch limit of X rows; submit this batch, then fill the rest"; submit the current batch, come back and click again.
- Replace confirmation: when the list already holds rows you typed, the click asks "Replace the current requirement list?" first; cancel keeps your text as it was.
- What a row carries: the requirement title, plus an acceptance-criteria line when the requirement has one — the same text channel as manual rows.
- Failures: "Continue filling failed; no rows were added" means nothing was half-inserted; retry later or add the rows by hand in the requirement list.

$mgen$ || '## Frequently asked questions'
      ),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'A'
  AND sort_no = 1
  AND lang = 'en'
  AND body_md NOT LIKE '%One-click fill of the uncovered requirement points%';

UPDATE tp_help_doc
SET body_md = replace(
        body_md,
        '## Frequently asked questions',
        $mgenus$## One-click fill of the uncovered requirement points
The batch generation area on the Cases page carries a "Fill them into the list" button. It turns this project's requirement points that no case covers yet into ready-to-generate input rows, so you do not type them one by one. The click shows its loading state and a counted progress line ("Filling 3/200…") in the same frame, and rows are appended in frame chunks so a long list never freezes the page.

- The receipt names two numbers: "Filled 200 rows; 640 requirement points in this project have no covering case". The first is how many rows this fill put in the list, the second is the project total; a difference between them means part of the list is still outside this batch.
- Continue filling: a "Continue filling (N left)" button appears beside the receipt; it appends the next batch to the end of the list and keeps the rows already there.
- Per-batch cap: one fill stops at the per-batch row limit and says "Reached the per-batch limit of X rows; submit this batch, then fill the rest"; submit the current batch, come back and click again.
- Replace confirmation: when the list already holds rows you typed, the click asks "Replace the current requirement list?" first; cancel keeps your text as it was.
- What a row carries: the requirement title, plus an acceptance-criteria line when the requirement has one — the same text channel as manual rows.
- Failures: "Continue filling failed; no rows were added" means nothing was half-inserted; retry later or add the rows by hand in the requirement list.

$mgenus$ || '## Frequently asked questions'
      ),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'A'
  AND sort_no = 1
  AND lang = 'en-us'
  AND body_md NOT LIKE '%One-click fill of the uncovered requirement points%';
