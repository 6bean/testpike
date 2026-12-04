<script setup lang="ts">
/**
 * Recorded run exchange: what was sent, what came back, and the assertion rows.
 *
 * Single rendering source — the run console's detail drawer and the upcoming
 * "what will be sent" preview both mount this component, so the two views can
 * never drift apart. Payload text arrives already sanitized (sensitive header
 * values masked) and is only formatted here; nothing is unmasked or re-sent.
 * Assertion outcomes are echoed from the recorded snapshot rows, never judged
 * a second time on the client.
 */
import { computed, ref, watch } from 'vue'
import { useI18n } from 'vue-i18n'
import { ElMessage } from 'element-plus'
import type { ApiRunExchange } from '@/api/apiTest'
import { ASSERTION_TYPE_META } from '@/utils/assertionForm'
import {
  assertionPayloadUnstructured,
  buildResponseView,
  parseAssertionRows,
  parseRequestView,
} from '@/utils/exchangeView'

const props = defineProps<{
  exchange: ApiRunExchange | null
  loading: boolean
  errorText: string
  /** "What will be sent" preview: there is no response yet, so that section is
   *  omitted instead of showing an empty shell. */
  responseHidden?: boolean
  /** Run console mount only: assertions can be edited and re-judged against the
   *  recorded snapshot, and response fields can be turned into assertion rows.
   *  The preview mount stays read-only, so no dead controls appear there. */
  editable?: boolean
}>()

const emit = defineEmits<{
  /** Edited assertion payload text; the page posts it to the judge-only door. */
  (e: 'rejudge', assertionsJson: string): void
  /** Assertion template row generated from a response field (JSON text). */
  (e: 'insert-assertion', rowJson: string): void
}>()

const { t } = useI18n()

const requestView = computed(() => parseRequestView(props.exchange?.request ?? ''))
const assertionRows = computed(() => parseAssertionRows(props.exchange?.assertions ?? ''))
const assertionsRawOnly = computed(() => assertionPayloadUnstructured(props.exchange?.assertions ?? ''))

const editingAssertions = ref(false)
const assertionsDraft = ref('')
const highlightedPath = ref('')

const responseView = computed(() => buildResponseView(props.exchange?.response ?? ''))
/** Path -> line index, so the assertion side can light the response line. */
const fieldLineByPath = computed(() => {
  const map = new Map<string, number>()
  responseView.value.fields.forEach((field) => map.set(field.path, field.lineIndex))
  return map
})
/** Line index -> field, so a response line can offer its assertion template. */
const fieldByLine = computed(() => {
  const map = new Map<number, { path: string; valueText: string }>()
  responseView.value.fields.forEach((field) => map.set(field.lineIndex, field))
  return map
})
const hitLine = computed(() => (highlightedPath.value ? fieldLineByPath.value.get(highlightedPath.value) ?? -1 : -1))

/** A new recorded run replaced the previous one: drop the stale highlight and
 *  the stale editor text instead of carrying it across runs. */
watch(() => props.exchange, () => {
  highlightedPath.value = ''
  editingAssertions.value = false
  assertionsDraft.value = ''
})

/** Clicking a failed assertion row points at the response line holding its
 *  path. The path comes from the recorded row — nothing is matched again here. */
function onAssertionRowClick(row: { passed: boolean; target: string }): void {
  if (!props.editable || row.passed || !row.target.startsWith('$')) return
  highlightedPath.value = highlightedPath.value === row.target ? '' : row.target
}

function openEditor(): void {
  assertionsDraft.value = props.exchange?.assertions ?? ''
  editingAssertions.value = true
}

function cancelEditor(): void {
  editingAssertions.value = false
  assertionsDraft.value = ''
}

function submitRejudge(): void {
  emit('rejudge', assertionsDraft.value)
  editingAssertions.value = false
}

/** Response field -> assertion template row, appended to the open editor so the
 *  row lands where the user will submit it (never a silent copy elsewhere). */
function insertAssertion(field: { path: string; valueText: string }): void {
  const row = { type: 'body', op: 'exact', path: field.path, expect: field.valueText }
  emit('insert-assertion', JSON.stringify(row))
  const base = editingAssertions.value ? assertionsDraft.value : (props.exchange?.assertions ?? '')
  let rows: unknown[] | null = null
  try {
    const parsed: unknown = base.trim() === '' ? [] : JSON.parse(base)
    if (Array.isArray(parsed)) rows = parsed
  } catch {
    rows = null
  }
  assertionsDraft.value = rows === null
    ? JSON.stringify([row], null, 2)
    : JSON.stringify([...rows, row], null, 2)
  editingAssertions.value = true
}


/** Type caption reuses the builder's vocabulary (one type table in the app);
 *  entries whose caption is a locale key are resolved, plain captions pass. */
function typeLabel(type: string): string {
  const caption = ASSERTION_TYPE_META[type]?.label ?? type
  return caption.includes('.') ? String(t(caption)) : caption
}

function insertFromLine(index: number): void {
  const field = fieldByLine.value.get(index)
  if (field) insertAssertion(field)
}

async function copyBlock(text: string): Promise<void> {
  try {
    await navigator.clipboard.writeText(text ?? '')
    ElMessage.success(t('apitest.run.exchangeCopied'))
  } catch {
    ElMessage.warning(t('apitest.run.exchangeCopyFail'))
  }
}
</script>

<template>
  <div class="ap-exchange" data-test="apitest-exchange-panel">
    <p v-if="loading" class="ap-exchange-state" data-test="apitest-exchange-loading">
      {{ t('apitest.run.exchangeLoading') }}
    </p>
    <p v-else-if="errorText" class="ap-exchange-error" data-test="apitest-exchange-error">
      {{ errorText }}
    </p>
    <p v-else-if="!exchange" class="ap-exchange-state" data-test="apitest-exchange-empty">
      {{ t('apitest.run.exchangeEmpty') }}
    </p>
    <template v-else>
      <p class="ap-exchange-note" data-test="apitest-exchange-masked-note">
        {{ t('apitest.run.exchangeMaskedNote') }}
      </p>
      <p v-if="exchange.truncated" class="ap-exchange-hint" data-test="apitest-exchange-truncated">
        {{ t('apitest.run.exchangeTruncated', { bytes: exchange.rawBytes }) }}
      </p>

      <section class="ap-exchange-section" data-test="apitest-exchange-request">
        <header class="ap-exchange-head">
          <span class="ap-exchange-caption" data-test="apitest-exchange-caption-request">
            {{ t('apitest.run.exchangeRequest') }}
          </span>
          <el-button
            link
            type="primary"
            size="small"
            data-test="apitest-exchange-copy-request"
            @click="copyBlock(exchange.request)"
          >
            {{ t('apitest.run.exchangeCopy') }}
          </el-button>
        </header>
        <template v-if="!requestView.parseFailed">
          <dl class="ap-exchange-fields">
            <div class="ap-exchange-field">
              <dt>{{ t('apitest.run.exchangeRequestMethod') }}</dt>
              <dd data-test="apitest-exchange-request-method">{{ requestView.method || '—' }}</dd>
            </div>
            <div class="ap-exchange-field">
              <dt>{{ t('apitest.run.exchangeRequestUrl') }}</dt>
              <dd class="mono" data-test="apitest-exchange-request-url">{{ requestView.url || '—' }}</dd>
            </div>
          </dl>
          <template v-if="requestView.headers.length">
            <p class="ap-exchange-subcaption">{{ t('apitest.run.exchangeRequestHeaders') }}</p>
            <table class="ap-exchange-headers" data-test="apitest-exchange-request-headers">
              <tbody>
                <tr v-for="header in requestView.headers" :key="header.name">
                  <th scope="row">{{ header.name }}</th>
                  <td class="mono">{{ header.value }}</td>
                </tr>
              </tbody>
            </table>
          </template>
          <p class="ap-exchange-subcaption">{{ t('apitest.run.exchangeRequestBody') }}</p>
          <pre
            v-if="requestView.bodyText"
            class="ap-exchange-body mono"
            data-test="apitest-exchange-request-body"
          >{{ requestView.bodyText }}</pre>
          <p v-else class="ap-exchange-state" data-test="apitest-exchange-request-body-empty">
            {{ t('apitest.run.exchangeNoBody') }}
          </p>
        </template>
        <template v-else>
          <p class="ap-exchange-hint" data-test="apitest-exchange-request-raw-hint">
            {{ t('apitest.run.exchangeParseFallback') }}
          </p>
          <pre class="ap-exchange-body mono" data-test="apitest-exchange-request">{{ exchange.request }}</pre>
        </template>
      </section>

      <section v-if="!responseHidden" class="ap-exchange-section" data-test="apitest-exchange-response">
        <header class="ap-exchange-head">
          <span class="ap-exchange-caption" data-test="apitest-exchange-caption-response">
            {{ t('apitest.run.exchangeResponse') }}
          </span>
          <el-button
            link
            type="primary"
            size="small"
            data-test="apitest-exchange-copy-response"
            @click="copyBlock(exchange.response)"
          >
            {{ t('apitest.run.exchangeCopy') }}
          </el-button>
        </header>
        <div
          v-if="responseView.lines.length"
          class="ap-exchange-body mono"
          data-test="apitest-exchange-response-body"
        >
          <div
            v-for="(line, index) in responseView.lines"
            :key="index"
            class="ap-exchange-line"
            :class="{ 'is-hit': index === hitLine }"
            :data-test="index === hitLine ? 'apitest-exchange-response-hit' : undefined"
          >
            <span class="ap-exchange-line-text">{{ line }}</span>
            <button
              v-if="editable && fieldByLine.get(index)"
              type="button"
              class="ap-exchange-line-action"
              :data-test="`apitest-exchange-insert-${index}`"
              @click="insertFromLine(index)"
            >
              {{ t('apitest.run.insertAssertion') }}
            </button>
          </div>
        </div>
        <p v-else class="ap-exchange-state" data-test="apitest-exchange-response-empty">
          {{ t('apitest.run.exchangeBlockEmpty') }}
        </p>
      </section>

      <section class="ap-exchange-section" data-test="apitest-exchange-assertions">
        <header class="ap-exchange-head">
          <span class="ap-exchange-caption" data-test="apitest-exchange-caption-assertions">
            {{ t('apitest.run.exchangeAssertions') }}
          </span>
          <el-button
            v-if="editable && !editingAssertions"
            link
            type="primary"
            size="small"
            data-test="apitest-exchange-rejudge-open"
            @click="openEditor"
          >
            {{ t('apitest.run.rejudgeOpen') }}
          </el-button>
          <el-button
            link
            type="primary"
            size="small"
            data-test="apitest-exchange-copy-assertions"
            @click="copyBlock(exchange.assertions)"
          >
            {{ t('apitest.run.exchangeCopy') }}
          </el-button>
        </header>
        <template v-if="editingAssertions">
          <p class="ap-exchange-hint" data-test="apitest-exchange-rejudge-hint">
            {{ t('apitest.run.rejudgeHint') }}
          </p>
          <textarea
            v-model="assertionsDraft"
            id="apitest-exchange-assertions-editor"
            class="ap-exchange-editor mono"
            rows="8"
            :aria-label="t('apitest.run.exchangeAssertions')"
            data-test="apitest-exchange-rejudge-editor"
          ></textarea>
          <div class="ap-exchange-editor-actions">
            <el-button
              size="small"
              type="primary"
              data-test="apitest-exchange-rejudge-submit"
              @click="submitRejudge"
            >
              {{ t('apitest.run.rejudgeSubmit') }}
            </el-button>
            <el-button size="small" data-test="apitest-exchange-rejudge-cancel" @click="cancelEditor">
              {{ t('apitest.run.rejudgeCancel') }}
            </el-button>
          </div>
        </template>
        <table
          v-if="assertionRows.length"
          class="ap-exchange-asserts"
          data-test="apitest-exchange-assertions-table"
        >
          <thead>
            <tr>
              <th>{{ t('apitest.run.exchangeAssertionType') }}</th>
              <th>{{ t('apitest.run.exchangeAssertionNote') }}</th>
              <th>{{ t('apitest.run.exchangeAssertionExpect') }}</th>
              <th>{{ t('apitest.run.exchangeAssertionActual') }}</th>
              <th>{{ t('apitest.run.exchangeAssertionResult') }}</th>
            </tr>
          </thead>
          <tbody>
            <tr
              v-for="row in assertionRows"
              :key="row.index"
              :data-test="`apitest-exchange-assertion-row-${row.index}`"
              :class="{ 'is-linked': editable && !row.passed && row.target.startsWith('$') }"
              @click="onAssertionRowClick(row)"
            >
              <td>{{ typeLabel(row.type) }}</td>
              <td class="mono">{{ [row.target, row.op].filter((part) => part).join(' · ') || '—' }}</td>
              <td class="mono ap-exchange-cell">{{ row.expectText || '—' }}</td>
              <td class="mono ap-exchange-cell">{{ row.actualText || '—' }}</td>
              <td>
                <span
                  class="ap-exchange-verdict"
                  :class="row.passed ? 'is-pass' : 'is-fail'"
                  :data-test="`apitest-exchange-assertion-verdict-${row.index}`"
                >
                  {{ row.passed ? t('apitest.run.exchangeAssertionPass') : t('apitest.run.exchangeAssertionFail') }}
                </span>
              </td>
            </tr>
          </tbody>
        </table>
        <pre
          v-else-if="assertionsRawOnly"
          class="ap-exchange-body mono"
          data-test="apitest-exchange-assertions-raw"
        >{{ exchange.assertions }}</pre>
        <p v-else class="ap-exchange-state" data-test="apitest-exchange-assertions-empty">
          {{ t('apitest.run.exchangeAssertionsEmpty') }}
        </p>
      </section>
    </template>
  </div>
</template>

<style scoped>
.ap-exchange {
  display: flex;
  flex-direction: column;
  gap: 12px;
}

.ap-exchange-state,
.ap-exchange-note,
.ap-exchange-hint {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--tp-text-secondary, #86909c);
}

.ap-exchange-error {
  margin: 0;
  font-size: 12px;
  line-height: 1.6;
  color: var(--el-color-danger);
}

.ap-exchange-section {
  display: flex;
  flex-direction: column;
  gap: 6px;
}

.ap-exchange-head {
  display: flex;
  align-items: center;
  justify-content: space-between;
  gap: 12px;
}

.ap-exchange-caption {
  font-weight: 600;
}

.ap-exchange-subcaption {
  margin: 4px 0 0;
  font-size: 12px;
  color: var(--tp-text-secondary, #86909c);
}

.ap-exchange-fields {
  display: flex;
  flex-wrap: wrap;
  gap: 8px 20px;
  margin: 0;
}

.ap-exchange-field {
  display: flex;
  gap: 6px;
  font-size: 12px;
}

.ap-exchange-field dt {
  color: var(--tp-text-secondary, #86909c);
}

.ap-exchange-field dd {
  margin: 0;
  word-break: break-all;
}

.ap-exchange-headers,
.ap-exchange-asserts {
  width: 100%;
  border-collapse: collapse;
  font-size: 12px;
}

.ap-exchange-headers th,
.ap-exchange-headers td,
.ap-exchange-asserts th,
.ap-exchange-asserts td {
  padding: 4px 8px;
  text-align: left;
  vertical-align: top;
  border-bottom: 1px solid var(--tp-border-quiet, rgba(0, 0, 0, 0.06));
}

.ap-exchange-headers th[scope='row'] {
  width: 30%;
  font-weight: 500;
  color: var(--tp-text-secondary, #86909c);
}

.ap-exchange-asserts thead th {
  font-weight: 600;
  color: var(--tp-text-secondary, #86909c);
}

.ap-exchange-cell {
  max-width: 240px;
  word-break: break-all;
  white-space: pre-wrap;
}

.ap-exchange-verdict.is-pass {
  color: var(--el-color-success);
}

.ap-exchange-verdict.is-fail {
  color: var(--el-color-danger);
}

.ap-exchange-line {
  display: flex;
  align-items: baseline;
  gap: 8px;
  border-radius: 3px;
}

.ap-exchange-line-text {
  flex: 1 1 auto;
}

.ap-exchange-line.is-hit {
  background: var(--el-color-danger-light-9, rgba(245, 108, 108, 0.12));
  box-shadow: inset 0 0 0 1px var(--el-color-danger-light-5, rgba(245, 108, 108, 0.35));
}

.ap-exchange-line-action {
  visibility: hidden;
  flex: 0 0 auto;
  padding: 0 6px;
  border: 1px solid var(--el-border-color);
  border-radius: 4px;
  background: var(--el-bg-color);
  color: var(--el-color-primary);
  font-size: 12px;
  line-height: 18px;
  cursor: pointer;
}

.ap-exchange-line:hover .ap-exchange-line-action,
.ap-exchange-line:focus-within .ap-exchange-line-action {
  visibility: visible;
}

.ap-exchange-asserts tbody tr.is-linked {
  cursor: pointer;
}

.ap-exchange-editor {
  width: 100%;
  box-sizing: border-box;
  padding: 8px 10px;
  border: 1px solid var(--el-border-color);
  border-radius: 6px;
  font-size: 12px;
  line-height: 1.5;
  resize: vertical;
}

.ap-exchange-editor-actions {
  display: flex;
  gap: 8px;
}

.ap-exchange-body {
  margin: 0;
  max-height: 320px;
  overflow: auto;
  padding: 8px 10px;
  border-radius: 6px;
  background: var(--tp-fill-quiet, rgba(0, 0, 0, 0.04));
  font-size: 12px;
  line-height: 1.5;
  white-space: pre-wrap;
  word-break: break-all;
}
</style>
