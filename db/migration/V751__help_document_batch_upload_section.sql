-- Migration V751: the requirement-extraction help chapter gains the
-- batch-upload section (zh) and the domain's first English twin row (en),
-- so the multi-file upload behaviour and its help text travel in one batch.
-- The zh chapter keeps its current content version; the en row is authored
-- from the zh source in the same migration so the pair-version check stays
-- green. Seeded corpus rows keep translation_source at its 'human' default
-- (the 'ai' origin marks rows written by the runtime completion channel).
-- Idempotent: the zh UPDATE guard matches a heading that only exists before
-- the first application, so a second run changes nothing; the en INSERT is
-- ON CONFLICT DO NOTHING on (domain_code, sort_no, lang).
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(
        replace(
          body_md,
          '## 常见问题',
          $mhsn$## 怎么一次上传多份文档
一批需求文档或原型图几十份时，不用一份一份传。打开「上传文档」对话框，在系统文件选择窗里按住 Ctrl（macOS 用 Command）点选多个文件，或把多个文件一次性拖进对话框——落进来后每个文件单独一行，显示文件名与大小，行尾可「移除文件」，列表尾部有「清空全部」，选错随时摘除重选。全部选好再点「上传」，整批文件一次请求提交，服务端逐个文件走与单件上传完全相同的校验和解析入库流程：合格的逐个入库，不合格的不连坐。
- 整批结果：完成后提示「批量上传完成：成功 N 个，失败 M 个」；成功入库的文档自动出现在文档列表里，不需要手动刷新。
- 部分失败：失败的文件逐个点名（文件名加具体原因，如「不支持 .zip 格式」「文件超过大小上限 50MB，请拆分后重试」），每行带「重试该文件」按钮——只想补那一份坏文件就点它，其余已成功的文件不受影响；补传成功后提示「文件「××」已重试上传成功」。
- 选得太多：单批文件数默认上限 50，可在「系统设置 → 配置中心」调整 upload.batch.max-files；超限时对话框会点名「本次选择了 X 个文件，超过单批上限 50」，按提示拆成多批即可，校验通过前提交按钮保持不可点。

$mhsn$ || '## 常见问题'
        ),
        '- **为什么上传失败？**',
        '- **一批里有一份文件不合规，整批都会被拒吗？** 不会。校验与解析逐件独立，不合规的那件被点名（文件名+原因），其余照常入库；改好格式或拆分后，单独点它那一行的「重试该文件」补传即可。
' || '- **为什么上传失败？**'
      ),
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'F'
  AND sort_no = 1
  AND lang = 'zh'
  AND body_md NOT LIKE '%怎么一次上传多份文档%';

INSERT INTO tp_help_doc (domain_code, sort_no, lang, title, body_md, version) VALUES
('F', 1, 'en', 'Upload documents, extract requirement points automatically', $mhdu$
## What you can do here
Requirements usually live inside a PRD or a Word file, and typing them out one by one into requirement points is slow and easy to miss. This page turns "document to requirement points" into a pipeline: upload Word (.docx), Excel (.xlsx), PPT (.pptx), PDF or Markdown, and the system splits the text along its chapter structure, extracts requirement points segment by segment and recognises acceptance criteria — you only confirm: what you accept enters the library, what does not fit is edited on the spot. Confirmed requirement points are the input source of AI generation, and the whole chain "document, requirement points, cases, review, coverage" starts here.

Entry: the left menu "Design cases -> Requirement extraction" manages documents and extraction; "Design cases -> Requirement points" confirms the results. All data follows the project selected in the top bar.

## Overall workflow
Upload documents -> automatic parsing into chunks -> start extraction -> requirement points produced one by one -> confirm or edit in Requirement points -> confirmed points become generation input -> start case generation.
- Upload documents: .md/.markdown, .pdf, .docx, .xlsx and .pptx are supported, a single file is capped at 50MB; format, spoofed extensions and size are validated at pick time. Legacy .doc/.xls/.ppt files are rejected — save them in the new format and upload again.
- Automatic parsing: the document is split into chunks along its chapter structure, keeping the three-level mapping document, chapter, requirement point.
- Start extraction: chapters are read one by one, producing requirement points and recognising acceptance criteria.
- Confirm results: unconfirmed items are only candidates and never take effect automatically.
- Feed generation: once confirmed, requirement points are directly usable by AI generation.

## How to use it, step by step
1. **Upload documents**: open "Design cases -> Requirement extraction", upload the requirement document and choose its category (see "Document categories" below). A format outside the allow-list or a file over the size cap is rejected on the spot with the reason named; split large documents first.
2. **Start extraction**: after a successful upload and parse, click the extract action. Extraction is a background task with live progress; keep working elsewhere and come back for the results.
3. **Batch confirmation**: review the extracted points under "Design cases -> Requirement points" — confirm what is right; edit what is too coarse (split it), merge what is too fine, reword what is imprecise, then confirm. The clearer the source chapters, the better the extraction granularity.
4. **Feed generation**: confirmed points can start case generation (one click for a single point, batch for many) or fill uncovered cells in the coverage matrix.
5. **Document revisions**: when the requirement document changes, upload the new version and extract again — results are compared against existing points and you confirm; existing conclusions are never silently overwritten.

## What the system does behind each step
- Every file first passes the format and size gate; failures get the exact reason. Passing files are converted to text, split along chapter structure, and each chunk is extracted on its own — an abnormal chapter only affects its own items, not the whole batch.
- Every requirement point records its origin (which document, which section) and jumps back to the source paragraph at any time, so "where did this come from" always has an answer.
- Unconfirmed results stay in candidate status; the generation chain only reads confirmed points — every requirement reaching the AI has passed human eyes.
- Extraction is produced item by item and is replay-safe: re-extracting the same document does not double the points; the system diffs old and new and you decide.

## Document categories
Each uploaded document carries one of four categories, which decide its role in the pipeline:
- Requirement document: the real source that drives requirement points and cases (PRD, requirement specification). After upload and parsing, extraction can be started directly.
- Test specification: describes test scope and spec; extraction can also be started from it.
- Data dictionary: field and table-structure reference.
- Reference evidence: background material for consultation only; extraction cannot be started from it.
The category can be changed row by row in the list. Changing it only affects whether extraction can be started afterwards; it never touches already-confirmed requirement points.

## Uploading many documents at once
When a batch of requirement documents or prototype screenshots runs to dozens, there is no need to upload them one by one. Open the "Upload documents" dialog: in the system file picker hold Ctrl (Command on macOS) and click several files, or drag them all into the dialog at once. Every picked file gets its own row showing name and size, with a per-row remove action and a "Clear all" action at the end of the list, so a wrong pick is easy to drop and re-pick. Then click "Upload": the whole selection is submitted in a single request, and the server runs exactly the same validate, parse and store pipeline per file as a single upload — good files land one by one, bad files never drag their siblings down.
- Whole-batch result: a summary reads "Batch upload finished: N accepted, M rejected"; accepted documents appear in the document list automatically — no manual refresh needed.
- Partial failure: every rejected file is itemised by name with its concrete reason (e.g. an unsupported extension, or a size over the 50MB cap), and each row carries a "Retry this file" button — repair or split the bad file and retry just that row; accepted files stay untouched, and a successful retry reports that the file was uploaded on retry.
- Too many picked: one batch allows at most 50 files by default (hot-updatable under System Settings -> Config Center as upload.batch.max-files). Exceeding the ceiling shows a message naming the selection count and the ceiling while the submit button stays disabled — drop some files or split into smaller batches as the message says.

## Frequently asked questions
- **Does one bad file reject the whole batch?** No. Validation and parsing run per file: the offending file is named with its reason, the rest are stored as usual; fix it and use "Retry this file" on its row — accepted siblings are unaffected.
- **Why did an upload fail?** Two common families: the format is not in the allow-list (.md/.markdown/.pdf/.docx/.xlsx/.pptx; save legacy .doc/.xls/.ppt in a new format first), or the file is over the 50MB cap. Split or convert as prompted, then re-upload.
- **The extracted points are too coarse or too fine?** Edit, merge or split them directly on the confirmation page; your version is what gets stored. Messy chapter nesting hurts granularity — tidy the sub-headings in the source document first.
- **Why is a point not in the generation list?** It is not confirmed yet. Unconfirmed items are only candidates; AI generation picks up confirmed ones.
- **Can a changed document be re-extracted?** Yes. Upload the new version, extract again, and the results are compared with existing points for you to confirm — existing points are never silently rewritten.

## The "uncovered chunks" hint in the extraction preview
After an extraction round, if some chunks produced no requirement points, a yellow banner appears above the preview table saying N chunks produced nothing and inviting you to click a chunk number to see the source text, the reason and the "re-extract this chunk" entry. The chunk number is a button; the window shows three things at once:
- **Why nothing was extracted**: a reason card at the top, e.g. "this chunk holds only X characters" — thin chunks usually carry no standalone requirement point; when no reason was recorded the card says so honestly and invites a targeted re-extraction to verify.
- **What the source looks like**: the body header marks which chunk of the document this is and its character count, and the context area (previous chunks) is expanded by default — a thin chunk alone makes it easy to misjudge a real miss; with the preceding text visible you can tell at a glance. Neighbour rows keep their own context entry, and the area ends with a back-marker to the current chunk.
- **What to do next**: the "re-extract this chunk" button at the bottom starts a targeted round for this single chunk; results appear in the preview list directly and still enter the library only after you tick them. If you judge nothing is missing, leave it — the banner blocks nothing.
If a "dimensions not yet covered" line follows, that is the targeted entry for a whole category the list is missing; one click starts the supplementary extraction — existing items stay, new ones still need per-item confirmation.
- **Does a re-extraction redo the whole document?** No — "re-extract this chunk" processes only the chunk you opened. If an extraction for the same document is already running, the hint asks you to wait for it to finish. After a document is re-parsed, old chunk numbers expire; open the latest preview and use the new ones.
- **Why do some chunks produce nothing?** Most often they were cut into one-sentence thin slices, or they are formatting content (tables of contents, headers, appendix lists). Read the reason card, then the context: a real miss gets "re-extract this chunk"; noise is simply left alone and never blocks confirming the rest.
- **How much preceding context is carried?** Previous chunks come under a shared character budget; when it runs out the furthest neighbours are dropped first, while the per-row context entry stays, so walking back chunk by chunk always works.

## The "contradiction records" column
When several documents are extracted jointly, the same requirement point may be written inconsistently across them (e.g. two documents giving different length caps to one field). The system collects such conflicts into contradiction cards, shown in the "contradiction records" column of the preview table — the column appears only when the round actually found conflicts.
- **See the conflict**: each card lists every participating document's original wording line by line, each line with an "adopt this one" button.
- **Choose**: clicking "adopt this one" submits directly — the chosen wording replaces every preview item the card touches, and the confirmation banner updates in place.
- **Change your mind**: an adopted card shows a green badge; re-open the preview and pick another wording to override the previous choice.
- **Leave it for now**: contradiction cards never block other items; untouched entries keep the default wording the system shows, reviewable before confirming.
- **Are contradictions and ambiguity the same?** No. A contradiction is a cross-document conflict needing an explicit "adopt"; ambiguity means one passage itself reads two ways — a reminder only, no action required.
- **Why is there no contradiction column in my preview?** The column appears only when a joint extraction found cross-document conflicts; single-document rounds or conflict-free rounds show none.
- **The button greyed out after clicking?** Only one adoption is in flight at a time and the grey is the short in-flight state; if it finally fails, the error names the contradiction record and you re-choose in the preview.

## The "ambiguity" marker next to titles
A yellow ambiguity badge to the right of a requirement point title means that passage reads more than one way in the source (vague references, a sentence that takes two meanings in context); the number counts the ambiguous spots, and hovering lists each spot's source wording. The marker only informs: accept the current reading and confirm, or — when the two readings diverge a lot — check the source-text column first, or fix the document and re-extract.

## How to start a joint extraction
The per-row extract action handles that single document. To extract several documents together (a requirement specification plus prototype notes, say), use "joint extraction":
1. **Put them in one document set**: in the document list, tick the documents, choose "assign to document set" from the batch bar, then pick or create a document set.
2. **Tick at least two documents of the same set**: the "joint extraction" button in the batch bar then unlocks; while disabled, hovering says exactly what is missing (e.g. the ticked rows belong to different sets).
3. **Review the results**: one joint round covers the whole set and opens the preview automatically; cross-document conflicts surface as contradiction cards and multi-reading titles carry ambiguity markers.
- **How is it different from the row extract button?** The row button processes that one document; joint extraction treats every document in the set as one body of material, and conflicts and ambiguity are judged within that scope.
- **The button stays grey?** Read the hover hint: fewer than two documents are ticked, or the ticked rows sit in different sets — assign them to one set first, then tick at least two of them.
- **"Joint extraction could not start"?** The set may have no extractable document yet (all still parsing, or all moved out); follow the hint back to the document list, make sure parsed documents remain in the set, and retry.
$mhdu$, '2.93')
ON CONFLICT (domain_code, sort_no, lang) DO NOTHING;
