-- Help chapter amendment (localized error contract rollout):
-- config-write refusals now carry a stable message key and render in the
-- current UI language, but the administrator chapter never described that
-- the refusal sentence follows the header language switch. R61 requires the
-- help chapter to change in the same batch as the behavior. Idempotent
-- full-body replacement anchored on (domain_code, title), same shape as the
-- previous amendments.
UPDATE tp_help_doc
SET body_md =
 '## 这一页能做什么' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '面向管理员：新用户开通、给角色配权限、维护系统运行参数、接入大模型与托管账号，再靠审计日志、调度健康卡、执行器池这些页面把平台日常运行看住。这一章按“新人管理员上任第一天”的顺序讲每一步在哪点、点了会发生什么，改错了如何在审计里追回来。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '' || E'\n' ||
 '## 总体流程' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '建用户分角色 → 角色勾权限 → 系统配置调运行参数 → 大模型配置接入模型 → 凭据保险箱托管测试账号 → 审计日志查留痕 → 调度健康卡与执行器池巡检。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 建用户：本地账号或单点登录两种登录方式按装机选择。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 配权限：角色是权限的载体，用户通过角色间接获得能力。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 调参数：生成上限、保留天数、自动建单等开关集中在一页。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 接模型：地址、密钥、配额在大模型配置维护，密钥打码不可回看。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 托管账号：被测系统口令进凭据保险箱，执行引用不落明文。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 巡检：谁改过什么、定时有没有跑、机器够不够用，三张页面回答。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '' || E'\n' ||
 '## 怎么用（按操作顺序）' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '1. **开账号**：进入「系统管理 → 用户管理」新建账号并分配角色；平台支持本地账号密码与公司单点登录两种方式，装机时定好默认，页面会按当前方式给出对应的录入项。停用账号用于人员离岗——停用后立即无法登录，历史操作记录保留可查。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '2. **配权限**：进入「系统管理 → 角色管理」，权限清单按功能分组列出，逐组勾选保存即生效；一个角色对同一功能同时有允许和禁止时，禁止优先。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '3. **改运行参数**：进入「系统管理 → 系统配置」，按分组管理各配置项（如单批生成上限、数据保留天数、缺陷自动建单开关），保存后立即生效，无需重启服务；保存被拒绝时，提示语会用当前界面语言点名出问题的键名（或参数值）并给出修改入口，切换顶栏语言后新的提示随之换语言。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '4. **接入大模型**：进入「系统管理 → 大模型配置」维护模型地址、密钥与配额；页面一律打码显示密钥，无法查看原文，更换或轮换只能重新录入。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '5. **托管测试账号**：被测系统的账号口令录入「凭据保险箱」，执行时按名引用，明文不出现在用例与脚本里。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '6. **巡检平台**：「系统管理 → 调度健康卡」看定时任务有没有按时触发、漏跑点名；「执行器池」看跑用例的机器编组与容量分配；「审计日志」查谁在什么时间改了什么；危险删除走「删除审批」确认留痕。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '' || E'\n' ||
 '## 操作背后系统做了什么' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 权限从功能点到权限键只维护一份清单，角色页勾选、页面按钮显隐、接口校验三处消费同一来源，所以「没勾的权限」在菜单、按钮、接口层同时不可见、不可调，不存在绕过入口。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 保存类操作被拒绝时，服务端除了可读文字还附带一个稳定的错误标识与涉及的参数值；前端按当前界面语言把标识翻成对应句式的提示再上屏，未接入该机制的老接口原样显示服务端文字，处理入口不变。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 文件类数据（录屏、截图、导入附件）的存储位置由配置切换本地磁盘或对象存储，业务功能无感知。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 脚本运行时自动收集浏览器日志与网络请求，供失败分析定位；每次敏感写入都留有双重校验的审计记录；提交类操作有重复保护，双击不会生成两条数据。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 密钥与凭据全程加密存储，任何角色都无法反看明文，重置后旧值即刻作废；执行器运行到引用凭据的步骤时才就地取用，用完不留副本，日志与回传数据里一律打码。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- 平台不绑定任何特定厂商服务，可独立部署运行；关键接口另存性能基线，变慢时可与历史对比发现。需要查某项配置来龙去脉，见帮助中心《版本回滚、不稳定用例与进度跟踪》章的保留策略说明。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '' || E'\n' ||
 '## 常见问题' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- **为什么某人看不到某个菜单？**——他的角色没勾选对应权限；找管理员在「角色管理」补勾，保存后刷新页面即可见。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- **为什么配置改了不生效？**——先确认保存成功且分组没改错；个别配置只作用于新任务（如保留天数、生成上限），对进行中的任务不回溯。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- **报错提示的文字会跟着界面语言变吗？**——会。切换顶栏语言后，新的报错与拒绝提示自动按所选语言显示，句子里始终点名出问题的键名或参数值，并写清修改入口（哪个页面、哪个字段）；个别尚未接入的旧提示会原样显示服务端文字，不影响处理路径。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- **为什么密钥显示成星号、还取不出来？**——密钥加密存储、页面强制打码是设计如此；任何角色都无权限反看明文，遗忘了只能重置后重新录入。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- **定时任务昨晚没跑怎么发现？**——每天早上看「调度健康卡」，漏跑会点名到具体任务与时间点，不用挨个翻记录；卡片上能直接看到最近一轮心跳与下次预计触发时间。' || E'\n' || -- no-cjk-keep: help chapter content (zh-first seed)
 '- **权限改完怎么确认改对了？**——保存后到「系统管理 → 审计日志」按人按时间查这条变更记录，改前的勾选与改后的勾选都在留痕里，出错也能对照还原。' || E'\n', -- no-cjk-keep: help chapter content (zh-first seed)
    updated_at = CURRENT_TIMESTAMP
WHERE domain_code = 'K' AND title = '管理员：权限、配置与平台保障'; -- no-cjk-keep: anchor title is business data (zh row identity)
