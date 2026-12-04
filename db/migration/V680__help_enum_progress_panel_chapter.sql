-- Help-chapter sync for the pre-submit enumeration progress panel (the
-- batch generation flow now shows a live per-row enumeration panel above
-- the action area; R61: behaviour change and chapter edit land together).
-- Four anchored replaces: the overview line and step 3 describe the panel
-- rows, the "what the system does" bullet names the fan-out key and its
-- door path, and two FAQ entries teach the running and failure postures.
-- Idempotent on replay: the NOT LIKE guard matches the new panel title,
-- which the previous body never contained.
--
-- Flyway is not wired in this project: apply manually to the target
-- database, then regenerate db/schema-init.sql with tools/ops/gen_schema_init.sh.

UPDATE tp_help_doc
SET body_md = replace(
      replace(
        replace(
          replace(body_md,
            '批量多选一起提交，页面实时显示进度 x/N。',
            '批量多选一起提交，提交瞬间右栏「场景枚举进度」面板实时逐行回显。'),
          '页面实时显示进度 x/N；个别失败只重试失败项，不用整批重跑',
          '提交瞬间右栏常驻「场景枚举进度」面板，逐行列出需求摘要、状态与耗时，进行中标签显示「枚举中 已完成/总数」，单行等待超过 2 秒会显示已进行秒数；枚举结束后面板保留可回看，失败行只标注原因，重试失败项即可，不用整批重跑'),
        '不会无限扩张。',
        '不会无限扩张（提交前的逐行枚举默认同时处理 3 行，参数 ai.gen.scenario-preview.concurrency 在「系统设置 → 参数设置」可调整为 1~8，修改即时生效；某行枚举失败不会阻断其余行，也不会静默少出用例）。'),
      '- **确认弹窗提示自动枚举没成功，本批只按一条走？**',
      '- **批量生成点了之后右栏「场景枚举进度」面板一直在动，是卡住了吗？** 不是，面板正逐行等待模型返回：进行中标签显示「枚举中 已完成/总数」，单行等待超过 2 秒会显示已进行秒数与「服务端仍在逐行枚举」说明；想先删减场景，直接点「场景预览圈选」重新发起预览；想加快提交前枚举，请管理员在「系统设置 → 参数设置」调高参数 ai.gen.scenario-preview.concurrency。
- **枚举面板里有行显示失败，会影响整批吗？** 不会。失败行只标注原因，其余行照常完成，确认弹窗里的条数按成功行折算；需要补齐失败行，点「场景预览圈选」对该需求点重新发起预览即可。
- **确认弹窗提示自动枚举没成功，本批只按一条走？**'),
    updated_at = now()
WHERE domain_code = 'A' AND title = '从需求一键生成结构化用例'
  AND body_md NOT LIKE '%场景枚举进度%';
