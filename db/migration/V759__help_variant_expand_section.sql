-- Migration V759: the evaluation-set help chapter gains the variant-expansion
-- section (zh) and the domain's first English twin row (en), so the new
-- "one question becomes a family of questions" workflow and its help text
-- travel in one batch. The zh chapter keeps its current content version; the
-- en row is authored from the zh source in the same migration so the
-- pair-version check stays green.
-- Idempotent: the zh UPDATE guard matches a heading that only exists before
-- the first application, so a second run changes nothing; the en INSERT is
-- ON CONFLICT DO NOTHING on the (domain_code, sort_no, lang) row.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(
        body_md,
        '## 常见问题',
        $v759z$## 变体扩展：把一套题扩成一族考卷
同一道题换个全角半角、换个排版、换个边界值，就能看出裁判稳不稳。「变体扩展」按登记好的策略批量裂变同族样本：选中评测集后，点筛选区右侧的「变体扩展」打开「变体扩展生成新样本」对话框。
- 第一步「选择来源与策略」：来源二选一——「当前评测集样本」在已发布的卷面上裂变；「需求点」输入关键字搜索当前项目需求点，系统以标题提问、按验收标准草拟答案（对话框会提示：草拟的答案需人工复核后再用于评测）。「扩展策略（来自登记目录，可多选）」列出服务端登记的全部策略，每条带「确定性」或「模型驱动」类型标注；某策略未开启时勾选区会点名它的参数键和开启入口（「系统设置 - 参数配置」）。「每批生成条数」留默认即可，超过服务端上限会被拒绝并提示参数名 judge.variant-expand.max-rows，可在「系统设置 - 参数配置」调整。
- 第二步「生成过程」：点「发起扩展」后对话框显示「批次 N 已受理」，过程明细在行内子窗滚动回放（生成中 → 已完成），不需要手动刷新；完成后新样本自动发布为新版本，历史版本原样保留。
- 回看与回退：点筛选区右侧的「扩展批次」打开「变体扩展批次台账」，每行显示批次号、目标评测集、版本、产出行数；「进程详情」随时回放该批次的完整过程（批次已终态时按游标分段加载）；发现扩错了点「回退」，确认后仅移除该批次生成的样本，其余样本与已冻结的旧版本不受影响。
- 未选评测集名称、顶栏未选项目、或一个策略都没勾选时，发起按钮会点名缺了哪一项，补齐即可继续。

$v759z$ || '## 常见问题'
      ),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'Y'
  AND sort_no = 2
  AND lang = 'zh'
  AND body_md NOT LIKE '%变体扩展：把一套题扩成一族考卷%';

INSERT INTO tp_help_doc (domain_code, sort_no, lang, title, body_md, version) VALUES
('Y', 2, 'en', 'Evaluation sets and question generation: build an AI exam from scratch', $v759e$
## What you can do here
An evaluation set is the "exam paper" the AI judge reads: a collection of samples with expected outputs, managed by name and version. This page answers the three questions new users ask most: what is on the paper (sample list), where the paper comes from (manual entry, promotion, AI question generation, variant expansion), and which versions have been published (version lineage and snapshots). To run a full AI evaluation: prepare an evaluation-set version here -> start and dispatch the run on the "Start evaluation & run history" page -> read the outcome on the "Evaluation report" page.
Entry: the left menu "Evaluation sets & question generation". All data follows the project selected in the top bar.

## Overall workflow
Build the paper -> publish a version -> hand it to the evaluation.
- Build the paper: use "Manual add" to type question/answer pairs, use "Sample promotion" to upgrade real execution results into exam questions, use "AI question generation" to author questions from project documents, or use "Variant expansion" to multiply existing questions into a family.
- Publish a version: every write is frozen as a new version number; older versions stay untouched.
- Hand it to the evaluation: pick this version on the start-evaluation page and the AI judge scores it question by question.

## How to use it (in operation order)
1. **Inspect a paper**: at the top of the page use "Select or type an evaluation set name" (the dropdown lists names seen in past evaluation runs; a brand-new set can simply be typed), enter a version, then click "Query samples"; use "Refresh" to re-read the latest state. The table lists sample ID, question input, expected output, source, sensitivity and creation time. With many rows, the instant filter box narrows by question or expected content, and the pagination controls at the bottom page through results.
2. **Add questions manually**: click "Manual add" to open the "Add samples manually and publish a new version" dialog, fill in the target evaluation set name, click "Add a row" for each question and complete "Question input (required)" and "Expected output (required)"; tick "Sensitive" where a masking reminder is needed. Once at least one row is filled, click "Publish new version". The page notes that the current version's samples are carried over — new rows are appended and the whole set is frozen as a new version; old versions are unaffected.
3. **Promote real results into questions**: the "Sample promotion" menu offers four channels: "Adoption promotion" (adopted cases become a new version), "Training sample promotion", "Batch promotion" (execution results of one batch) and "AI question generation". Batch promotion first requires checking failed or timed-out tasks of that batch; when the batch has none, the page says so directly and suggests another batch or running one first in the execution center. Checking nothing triggers the guard "Check at least one row before promoting". Batch candidates follow the top-bar project scope; with no project selected the page points you to the top bar first.
4. **Generate questions with AI**: open "AI question generation wizard" from the "Sample promotion" menu. Step "Choose documents": search current-project documents in the source field (no match prompts you to upload to the knowledge base first); leaving "Model (optional)" empty routes by the project default; click "Generate question preview". Generation runs in groups in the background — progress rows show which group and how many questions are produced, plus cost lines for blocks, input tokens, output tokens and the answering model; "View execution process" follows the detail. If nothing was produced, the page suggests trying another document. Step "Preview and select": each result lists question, answer and source; drop the answers you dislike, name the target evaluation set and click "Publish as new version"; "Back to documents" restarts the selection. Publishing without selecting any question prompts you to pick first.
5. **Expand questions into a family**: with an evaluation set selected, click "Variant expansion" beside the filter area to open the "Expand variants into new samples" dialog. Step "Source & strategies": pick the source — "Samples of the current evaluation set" multiplies what is already on the paper, or "Requirement point" asks a question from the requirement title and drafts an answer from its acceptance criteria (the dialog reminds you that drafted answers need human review before use). "Expansion strategies (from the registered catalog, multi-select)" lists every server-registered strategy tagged "Deterministic" or "Model-driven"; a strategy that is switched off names its parameter key and the page where it is enabled (System settings - Configuration). "Rows per batch" is fine at its default; exceeding the server limit is rejected with the parameter name judge.variant-expand.max-rows, adjustable in System settings - Configuration. Click "Start expansion": step "Generation process" shows "Batch N accepted" with the run replayed in a scrolling sub-window (generating -> completed) — no manual refresh needed; finished samples are published automatically as a new version. Use "Expansion batches" beside the filter area to open the ledger: each row shows batch number, target set, version and produced rows; "Process details" replays the full run of that batch at any time, and "Roll back" removes only that batch's generated samples — everything else and all frozen versions stay intact.
6. **Trust the version number**: a bigger number is newer. Publishing never overwrites an old version, so samples referenced by historical evaluations remain queryable exactly as they were.

## What the system does behind your clicks
- The sample list reads the version snapshot of the evaluation set: what you see is exactly what was frozen at publication; later edits to the source cases never silently change a published version.
- Version increments, snapshot summaries and promotion eligibility checks (for example a batch record must be in a final state, an adopted case must pass its selection gate) are computed in one place on the server; this page presents results and never keeps a second copy of the math.
- AI question generation sends the document chunk by chunk to the model and records every chunk's token cost honestly; generated questions only enter the evaluation set after you select and publish them — nothing is written automatically.
- Variant expansion applies only strategies registered on the server; a batch writes its samples as one traceable group, which is why a single "Roll back" click can remove exactly that batch.
- Samples marked sensitive trigger a masking reminder when evaluation reports are produced, keeping sensitive content out of outward-facing artifacts.

## How to read the fidelity metric
The "document extraction fidelity" figure is aggregated from call ledgers. The numerator sums the tokens actually injected into the model per extraction call in the selected scope (both extraction and gap-filling passes, provider-measured): with multi-round extraction, each round also carries the chapter skeleton and the requirement-point list produced so far, and overlapping source segments are injected again — all of it counts in the numerator. The denominator estimates the source document tokens and counts them once. Because the numerator accumulates per round while the denominator counts once, the reading can exceed 100% — that is the metric behaving as designed, not a statistics error and not lost content.
A reading below 100% deserves more attention: relative to the document, a low share of injected content may mean some chapters were never covered; cross-check with the numerator/denominator line and the status badge on the card.
To drill into one document: open its extraction preview on the "Requirement extraction" page — the "This extraction read the source" tag above the result gives this round's injected and full-text token counts. The figure on this page totals all extraction calls, so it differing from a single-round preview is expected (different scope).

## Frequently asked questions
- **My evaluation set name is not in the dropdown?** The candidates come from past evaluation runs; for a set that has never been evaluated just type its name, or create its first version with "Manual add" first.
- **The query says the set or version does not exist?** The version number must be one this set has actually published; a wrong value is rejected with an explicit reason instead of returning an empty list that would look like an empty set.
- **The sample list is empty but the version exists?** That version was published with no samples; query a larger version number to see the latest one.
- **A promotion entry asks me to select a project first?** Batch and document candidates follow the top-bar project scope; pick the project in the top bar, then retry.
- **AI generation finished with zero questions?** A document that is too short or unlike the question style can yield nothing; the page suggests another document, and the cost lines show whether the model actually answered.
- **Can a wrong variant batch be undone?** Yes — open "Expansion batches", click "Roll back" on that batch row; only that batch's samples are removed, and the confirmation dialog names the batch, the set and the row count before anything happens.
- **A strategy is greyed out with a parameter key?** Model-driven strategies each carry an on/off switch. The dialog names the exact key; open System settings - Configuration, turn it on, then reopen the dialog to select it.
$v759e$, '3.00')
ON CONFLICT (domain_code, sort_no, lang) DO NOTHING;
