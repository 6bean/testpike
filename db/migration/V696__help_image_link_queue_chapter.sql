-- Help chapter for the picture-text confirmation queue (T743c face).
-- The queue door is a new user-visible capability on document rows, so the
-- chapter lands in the same batch (R61: behaviour and chapter travel together).
-- Section names are user-facing only; body carries operation information:
-- entry paths, button labels as rendered, parameter keys and their pages.
-- Idempotent on replay: ON CONFLICT on (domain_code, sort_no) rewrites the
-- same row, a second run changes nothing beyond updated_at.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version) VALUES
('F', '原型图与章节对不上号？图文确认队列逐行定夺', $mdq$
## 这一页能做什么
需求说明里常带几十张界面原型图：十万字的 Word 文档、批量上传的截图，图散在正文各处，哪张图讲的是哪一章的需求，机器只能给到候选。图文确认队列就是人和机器一起定夺这件事的入口——系统把每张原型图、它最可能对应的章节、把握程度一起列出来，你逐行点「挂接」或「拒绝」，把图文对上号。挂接之后，需求提取和用例生成会自动引用这些图示，生成的用例步骤里能看到原型页的字段与校验信息。

## 总体流程
上传含图文档 → 系统自动抽取内嵌图并生成图示摘要 → 图与章节自动匹配（位置结构明确的直接挂接，其余候选进入队列） → 你在「图文确认」入口逐行确认 → 已挂接的图示进入需求提取与用例生成

## 怎么用（按操作顺序）
1. 在「文档管理」页上传 Word 文档或原型图（与普通上传同一入口），等这篇文档的解析状态变为「解析成功」，系统会自动开始配图。
2. 在这篇文档的行操作里点「图文确认」，打开「图文匹配确认队列」弹窗。默认停在「待确认」页签：每行列出原型图、图示摘要、匹配章节、匹配方式（结构锚直挂 / 语义相似）和置信度百分比。
3. 这张图确实在说明该章节内容，点该行「挂接」；对不上就点「拒绝」。处理完该行自动离开待确认列表，其余行保持原位，不需要手动刷新整页。
4. 想回看处理结果，切换「已挂接」「已拒绝」页签；候选较多时用底部翻页按页浏览，每页条数可切换。
5. 弹窗关掉后想再打开：页面地址里带着队列定位参数（imgQueue），刷新或重开页面队列会直接回到这篇文档；也可以随时从行操作再点「图文确认」。

## 操作背后系统做了什么
- 含内嵌图的 Word 文档在解析时会按出现顺序抽出每一张图，内容相同的图片只保留一份，并记下它在正文里的页码与段落位置。
- 每张图交给视觉模型生成结构化摘要卡（页面名、导航、字段清单、操作、校验提示）。摘要还没生成时，列表如实显示「图示摘要尚未生成」，不影响你先看图直接判断。
- 匹配走两条通道：图片紧跟的标题正对应某一章时，按结构位置直接挂接（置信度 100%，无需人工处理）；其余按图摘要与章节文本的语义相似度取回排名靠前的候选，每张图最多取回的候选章节数由参数 doc.image.match.top-k 控制（默认 5）；相似度低于下限（参数 doc.image.match.queue-floor，默认 0.35，可在「系统设置 → 参数设置」调整，保存后立即生效）的候选不会进入队列，避免拿不相干的图凑数。
- 你的每次挂接、拒绝都会留下操作记录；后续需求提取与用例生成只引用「已挂接」状态的图示。

## 常见问题
- 队列是空的，什么都没列出来？ 只有含内嵌图的 Word 文档和图片文件会产生候选，且要等解析完成后候选才会出现。刚上传的文档请先等解析状态变为「解析成功」，或点队列右上角「刷新」重新读取。
- 能打开队列，但「挂接」「拒绝」按钮是灰的点不动？ 处理队列需要项目负责人或管理员权限；你可以先查看候选内容，页面会提示「需要项目负责人或管理员权限才能处理队列」。需要代为处理时联系项目管理员授权。
- 点「拒绝」之后又发现挂错了怎么办？ 拒绝记录保留在「已拒绝」页签可查。图本身还在文档里，需要重新对上号时，把该图单独作为图片文档再上传一次，它会重新进入匹配流程。
- 置信度 98% 是不是就不用看了？ 置信度只是相似度参考。语义相似通道的候选一律要等人确认才生效；宁可多花两秒确认，也不要不相关的图混进需求提取。结构锚直挂（置信度 100%）的才免确认。
- 待确认几十行要点到什么时候？ 位置结构明确的候选已经自动挂接，进入队列的都是机器拿不准的；列表按置信度从高到低排列，通常只有少数几行需要人工判断。
$mdq$, 6, '1.0')
ON CONFLICT (domain_code, sort_no) DO UPDATE SET title = EXCLUDED.title, body_md = EXCLUDED.body_md, version = EXCLUDED.version, updated_at = now();
