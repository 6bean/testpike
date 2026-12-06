import { createApp } from 'vue'
import { createPinia } from 'pinia'
import ElementPlus from 'element-plus'
import 'element-plus/dist/index.css'
import 'element-plus/theme-chalk/dark/css-vars.css'
import * as ElementPlusIconsVue from '@element-plus/icons-vue'

import App from './App.vue'
import router from './router'
import TimeCell from './components/TimeCell.vue'
import EmptyState from './components/EmptyState.vue'
import TableSkeleton from './components/TableSkeleton.vue'
import RowActions from './components/RowActions.vue'
import DataTablePage from './components/DataTablePage.vue'
import i18n from './utils/i18n'
import { permission } from './directives/permission'
import { installTableViewportHScrollbar } from './utils/tableViewportHScrollbar'
import { installElementPlusGlobalConfig } from './utils/elementPlusGlobalConfig'
import { installTableFocusReveal } from './utils/tableFocusReveal'
import { installTableLabelFocusGuard, installTableBodyClickJumpGuard } from './utils/tableLabelFocusGuard'
import './styles/theme.scss'

const app = createApp(App)

for (const [key, component] of Object.entries(ElementPlusIconsVue)) {
  app.component(key, component)
}

app.directive('permission', permission)

app.component('TimeCell', TimeCell)
app.component('EmptyState', EmptyState)
app.component('TableSkeleton', TableSkeleton)
app.component('RowActions', RowActions)
app.component('DataTablePage', DataTablePage)

app.use(createPinia())
app.use(router)
app.use(i18n)
app.use(ElementPlus)

// One app-level Element Plus config carries both the dialog dragging default
// (report 2026-11-23) and the UI locale for dialog services, which mount
// outside the router tree and therefore never see an in-tree provider (report
// 2026-12-05: English OK/Cancel inside a Chinese UI). Single provider call —
// a second one would replace the first. Runs before mount; config resolves at
// render time.
installElementPlusGlobalConfig(app)

app.mount('#app')

installTableViewportHScrollbar()
installTableFocusReveal()
installTableLabelFocusGuard()
// Plain-cell clicks hand focus to the EP tbody (tabindex=-1); on a table wider
// than its scroll port the browser reveals the whole body and the horizontal
// scrollbar snaps to the right (requirements-page report 2026-11-22). Site-wide
// single source — pages must not add local scroll-restore patches.
installTableBodyClickJumpGuard()
