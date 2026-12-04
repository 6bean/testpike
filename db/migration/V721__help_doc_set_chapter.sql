-- Help chapter for document sets (domain F).
-- The set doors just landed on the document list page, so the chapter
-- travels in the same batch (R61: behaviour and chapter move together).
-- Section names are user-facing only; body carries operation information:
-- entry paths, button labels as rendered, the 200-entry directory cap and
-- the permission door that guards writes. Duplicate names are legal by
-- design (V707 model note), and the copy says so instead of promising a
-- uniqueness rule that the server does not enforce.
--
-- Idempotent on replay: ON CONFLICT on (domain_code, sort_no) rewrites the
-- same row, a second run changes nothing beyond updated_at.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

INSERT INTO tp_help_doc (domain_code, title, body_md, sort_no, version) VALUES
('F', '文档越传越多不好管？用文档集把一批文档捆在一起', $mds$
## 这一页能做什么
一份需求常常不止一个文件：正文说明、原型截图、补充纪要各传各的，文档管理列表一长，就很难分清哪几份属于同一件事。文档集用来把一批文档捆成一个组：按需求或阶段归堆，筛选带一键只看这一堆，列表里的「所属集」列随时看得见归属。归组不影响解析——文档本体、已提取的需求点都原样保留，之后还能换组或移出。

## 总体流程
打开「文档管理」 → 勾选要成组的文档 → 「归入文档集」（选已有集，或输入新名称一步建集并归入） → 筛选带「全部文档集」下拉选中该集只看这一堆 → 需要调整时勾选后「移出文档集」

## 怎么用（按操作顺序）
1. 在侧栏「AI 需求」域打开「文档管理」页，先确认顶栏显示的是目标项目——文档集跟着项目切换，不同项目各有各的集。
2. 在列表勾选要成组的文档，列表上方会出现「已选 n 篇文档」的操作条，带「归入文档集」和「移出文档集」两个入口。
3. 点「归入文档集」弹出对话框：归到已有的集，用「选择已有文档集」下拉（支持按名称搜索，每个选项带着该集现有的文档数）；要开新组，直接在「或新建文档集并归入」里输入名称（输入框提示「输入新文档集名称（允许与已有集同名，重名时列表带编号区分）」），点「归入」一步完成建集加归入，不用再单独建一遍。
4. 完成后页面提示「已将 n 篇文档归入「名称」」，列表「所属集」列自动更新，不需要手动刷新整页。
5. 想只看某一堆：筛选带左侧的「全部文档集」下拉选中它即可；想找还没归组的文档，选「未归集」。筛选条件会写进页面地址，刷新、回退、把地址发给同事都能回到同一个视图。
6. 想把文档从组里摘出来：勾选后点「移出文档集」，确认框会点名数量并说明「文档本身不会被删除」，移出只解除分组关系。

## 操作背后系统做了什么
- 一个集就是「当前项目 + 一个名字」的分组：集按项目隔离；同一项目里允许出现同名集，分组以集本身为准，不按名字合并。新建了两个同名集时，下拉里这两项会自动带上「#编号」区分，配合各自的文档数，不会选错堆。
- 「或新建文档集并归入」是两步并作一步：先把集建好，再把勾选的文档移进去；任何一步失败都会提示失败原因，不会留下半截成功提示。
- 归入时服务端会逐篇核对文档归属：期间文档被删掉、或发现某篇其实属于别的项目，整个操作会被拒绝并点名是哪一篇，不会出现一半归进集、一半悄悄丢失。
- 分组只是组织方式：文档上传、解析、原型图转录、需求提取等既有环节完全不经过集，不受影响；移出同样不删除文档、不清空任何提取结果。
- 列表每行的「所属集」由服务端随列表直接带出。一个项目的集超过 200 个时，下拉只加载其中 200 个，落在加载范围外的集在列里以编号形式显示（例如 #123），不会悄悄留空让你以为没归组。
- 集名称最长 255 字，空的或超长的会被直接拒绝，并点名当前字数；集说明可选，最长 1000 字，同样超长即拒。
- 归入、移出、新建集需要项目的需求编辑权限（与编辑需求点是同一道门）；只读查看不受此限制。

## 常见问题
- 刚建的集在下拉里找不到？ 先核对顶栏项目是否切对了——文档集按项目隔离，跟着顶栏切换；再看这个项目的集数量是否超过了 200 个：超出的集不进下拉，「所属集」列会以编号显示，此时可用关键词搜索缩小范围，或先清掉不再需要的旧集。
- 同名建了两个集，会不会弄混？ 下拉里同名两项都带「#编号」和各自的文档数，一眼可分。想彻底区分建议给名字带上阶段或日期，再重新归组（把文档从旧集「移出」后「归入」新集即可）。
- 「移出文档集」会不会把文档删了？ 不会。确认框里写明了「文档本身不会被删除」，移除的只是分组关系，文档本体、解析状态、已提取的需求点都原样保留。
- 勾选了文档点「移出文档集」，提示「选中的文档还没有归入任何文档集」？ 说明这几篇当前都不在任何集里，属正常提示而不是报错：想成组请改用「归入文档集」，不想成组保持现状即可。
- 能不能把某一堆的视图直接发给同事？ 可以。筛选条件（包括选中的集）都在页面地址里，复制浏览器地址栏发给对方，对方登录后打开就是同一筛选视图；前提是对方对这个项目有查看权限。
$mds$, 7, '1.0')
ON CONFLICT (domain_code, sort_no) DO UPDATE SET title = EXCLUDED.title, body_md = EXCLUDED.body_md, version = EXCLUDED.version, updated_at = now();
