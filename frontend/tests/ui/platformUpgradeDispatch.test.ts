/**
 * Platform upgrade dispatch tab contract (lossless-upgrade management face).
 *
 * Static-source gates over the upgrade center view (precedent style =
 * focusRingSingleSource): the tab must offer a one-click dispatch that is
 * permission-gated, must never tell the operator to refresh by hand while an
 * upgrade runs (the list re-reads itself), must keep the step tail bounded so
 * the panel geometry cannot grow with the step count, and must map the
 * equal-version no-op verdict to an honest receipt sentence.
 *
 * Behavioral truth (dispatch → live badge → terminal receipt, repeated clicks
 * returning one command) is asserted in the E2E journey, not here.
 */
import { readFileSync } from 'node:fs'
import { describe, expect, it } from 'vitest'

const SRC = new URL('../../src', import.meta.url).pathname
const view = readFileSync(`${SRC}/views/cluster/UpgradeCenterView.vue`, 'utf-8')
const zh = readFileSync(`${SRC}/utils/locales/zh-CN.ts`, 'utf-8')
const en = readFileSync(`${SRC}/utils/locales/en-US.ts`, 'utf-8')

function platformPaneRegion(): string {
  const start = view.indexOf('name="platform"')
  expect(start, '升级中心必须存在平台升级页签').toBeGreaterThan(-1)
  const end = view.indexOf('</el-tabs>', start)
  expect(end, '平台升级页签必须收在页签容器内').toBeGreaterThan(start)
  return view.slice(start, end)
}

describe('平台升级页签（无损升级界面通道）', () => {
  it('页签承载发起入口且按钮同时受权限、主机、版本、防双击四道门钳制', () => {
    const pane = platformPaneRegion()
    expect(pane).toContain('data-test="upgrade-platform-dispatch"')
    expect(pane).toContain('!canDispatchPlatform || platformTokenId === null || !platformVersion || platformSubmitting')
    expect(view).toContain("auth.hasPerm('perm:cluster:platform:upgrade')")
  })

  it('页签内禁手动刷新指令形态：过程由自动跟随回路刷新，尾窗只做展示', () => {
    const pane = platformPaneRegion()
    expect(pane).not.toContain('手动刷新')
    expect(pane).not.toMatch(/upgrade-platform.*Refresh/)
    expect(view).toContain('const platformFollow = useListAutoFollow<FleetCommand>')
    expect(view).toContain('intervalMs: () => listAutoFollowMs.value')
  })

  it('尾窗行数有硬上限且旧帧先剪，几何恒定不随步骤数撑大', () => {
    expect(view).toContain('const PLATFORM_TAIL_CAP = 200')
    expect(view).toContain('if (platformFrames.value.length > PLATFORM_TAIL_CAP)')
    expect(view).toContain('platformFrames.value.splice(0, platformFrames.value.length - PLATFORM_TAIL_CAP)')
    expect(view).toMatch(/\.platform-tail\s*\{[^}]*max-height:\s*220px/)
  })

  it('同版本重复下发映射为如实回执；执行失败展示服务端点名的修法明细', () => {
    expect(view).toContain("includes('ALREADY_TARGET')")
    expect(view).toContain("t('upgrade.platformAlreadyTarget')")
    expect(view).toContain('data-test="upgrade-platform-failure"')
    expect(view).toContain(':description="platformReceiptText')
  })

  it('关闭态与缺参指路带权限键与入口路径字面', () => {
    expect(zh).toContain('perm:cluster:platform:upgrade')
    expect(zh).toContain('暂无已入池主机——请先在「注册令牌」')
    expect(en).toContain('perm:cluster:platform:upgrade')
  })

  it('双语 platform 键面全对称（文案单源=locale，缺一边即红）', () => {
    const keys = [...zh.matchAll(/^\s+(platform[A-Za-z]+):/gm)].map((m) => m[1])
    expect(keys.length).toBeGreaterThanOrEqual(25)
    for (const key of keys) {
      expect(en, `en-US 缺少 upgrade.${key}`).toContain(`${key}:`)
    }
  })
})
