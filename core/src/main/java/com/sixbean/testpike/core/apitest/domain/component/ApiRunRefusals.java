package com.sixbean.testpike.core.apitest.domain.component;

/**
 * Single-source refusal wording for the API run door, the executor result
 * recording path and the response snapshot compare flow, under the smart
 * guidance contract: every sentence echoes the offending submitted value,
 * quotes the on-screen repair entry in 「」, and keeps the legacy
 * capability clause contiguous so existing service and compare assertions
 * hold.
 *
 * <p>Quoted literals must match the shipped frontend wording of the API
 * test page (run set launcher, run history entry, response compare
 * button); executor-side sentences name the executor callback contract
 * first and the human verification route second.
 */
public final class ApiRunRefusals {

    /** Page that hosts the interface tree, the run door and the compare dialog. */
    public static final String API_TEST_ENTRY = "「接口测试」页";

    /** On-screen entry that lists run records of a collection. */
    public static final String RUN_HISTORY_ENTRY = "「接口集运行记录」";

    /** On-screen button that opens the response compare dialog. */
    public static final String COMPARE_BUTTON = "「比对响应」";

    /** On-screen detail panel that renders one run's request/response exchange. */
    public static final String EXCHANGE_ENTRY = "「运行交换明细」";

    /** On-screen button that launches a whole-collection run. */
    public static final String RUN_SET_BUTTON = "「运行整个接口集」";

    /** Cap of the echoed raw value so huge payloads never flood the banner. */
    private static final int ECHO_MAX = 200;

    /**
     * Stable fingerprint of the "waiting for an executor" wait reason. It is both
     * built into the sentence and matched by the resume scanner, so the wording
     * and the detection can never drift apart (single source).
     */
    public static final String FINGERPRINT_EXECUTOR_WAIT = "（当前没有在线执行器）"; // no-cjk-keep: user-facing message

    /**
     * Stable fingerprint of the "dispatch failed" wait reason (the sentence keeps
     * the hop number in front of it); the resume scanner matches this token.
     */
    public static final String FINGERPRINT_DISPATCH_FAILED = "跳派发失败"; // no-cjk-keep: user-facing message

    private ApiRunRefusals() {
    }

    public static String runRequestMissing(Long requestId) {
        return "运行必须指定 API 请求（本次提交 requestId=" + (requestId == null ? "空" : requestId)
                + "）；请在" + API_TEST_ENTRY + "先选中一个 API 请求再发起运行，批量场景可用"
                + RUN_SET_BUTTON;
    }

    /**
     * No-env run: recorded but never dispatched. The reason must ride on the run row
     * itself, otherwise the record sits at "queued" forever and the user reads it as
     * a hang (honest-state rule: name the missing input and the entry that fixes it).
     */
    public static String envMissing() {
        return "本次运行未派发：没有选择环境档案（envId 为空），请求没有发出去。请在" + API_TEST_ENTRY
                + "的请求表单右侧「环境档案」下拉选择一个环境（项目未建环境时先在「环境档案」新增），"
                + "然后重新点击运行";
    }

    public static String runRecordMissing(long runId) {
        return "运行记录不存在或已清理（运行 id= " + runId + "）；请在" + API_TEST_ENTRY + "的"
                + RUN_HISTORY_ENTRY + "刷新列表确认；记录被留存清理回收后，需重新发起一次运行才会再次出现";
    }

    public static String statusUnsupported(int status) {
        return "运行状态仅支持 0=待执行 / 1=通过 / 2=断言失败 / 3=执行错误 / 4=诚实跳过（收到 "
                + status + "）；请执行器侧按上述取值之一回传，人工核对请在" + API_TEST_ENTRY + "的"
                + RUN_HISTORY_ENTRY + "查看该运行的状态与错误信息";
    }

    public static String artifactRefTooLong(int maxChars, int submittedLength) {
        return "工件引用最长 " + maxChars + " 字（本次提交长度= " + submittedLength
                + "）；请执行器回传不超过 " + maxChars + " 字的产物引用，人工核对产物请在"
                + RUN_HISTORY_ENTRY + "的运行详情查看日志与快照";
    }

    public static String noDispatchSnapshot(long runId) {
        return "该运行未派发执行或派发单已清理，无响应快照可比对（运行 id= " + runId
                + "）；请先在" + API_TEST_ENTRY + "重新发起该运行，产生派发单后再勾选记录点"
                + COMPARE_BUTTON;
    }

    /**
     * Collection-run ledger opened before an environment was chosen: the advance
     * pass cannot dispatch, so the pending hop itself carries the missing input
     * and the repair entry instead of reading as a bare "queued" row.
     */
    public static String envMissingAtAdvance() {
        return "该集合运行未派发：发起时没有选择环境档案（本次 envId 为空），请求停在待执行。请在"
                + API_TEST_ENTRY + "选择「环境档案」后重新点" + RUN_SET_BUTTON
                + "；项目还没有环境时先在「环境档案」页新建一个环境并填写目标域名";
    }

    /**
     * Launch refused: no environment selected at the collection-run door. An
     * unlaunchable ledger would only leave hops at pending with no visible
     * cause, so the four preconditions are named up front instead.
     */
    public static String runSetEnvNotSelected() {
        return "本次集合运行未发起：没有选择环境档案（envId 为空），请求没有发出去。请在" + API_TEST_ENTRY // no-cjk-keep: user-facing message
                + "为这个接口集选择「环境档案」（项目还没有环境时先在「环境档案」新建并填写目标域名），" // no-cjk-keep: user-facing message
                + "然后重新点" + RUN_SET_BUTTON; // no-cjk-keep: user-facing message
    }

    /** Launch refused: the selected profile carries no target domain, so the
     * executor would have no host whitelist to send to. */
    public static String runSetEnvWhitelistEmpty(String envName) {
        return "本次集合运行未发起：所选环境档案「" + (envName == null ? "未命名" : envName) // no-cjk-keep: user-facing message
                + "」还没有填写目标域名（base_url 为空），执行机无法确定可访问的域名白名单。请在「环境档案」编辑该环境，" // no-cjk-keep: user-facing message
                + "填好目标域名后重新点" + RUN_SET_BUTTON; // no-cjk-keep: user-facing message
    }

    /** Launch refused: a variable reference has no producer before its hop and no
     * pool value, so the hop would send a literal placeholder. */
    public static String runSetVariableWithoutSource(int seqNo, String requestName, String key) {
        return "本次集合运行未发起：第 " + seqNo + " 跳「" + (requestName == null ? "" : requestName) // no-cjk-keep: user-facing message
                + "」引用的变量 {{VAR:" + key + "}} 在它之前没有请求产出，集合变量里也没有这个键。请在该跳之前补一个提取该键的请求" // no-cjk-keep: user-facing message
                + "（提取表达式里填 saveAs=" + key + "），或到" + API_TEST_ENTRY // no-cjk-keep: user-facing message
                + "该接口集的「变量」里填入初始值，然后重新点" + RUN_SET_BUTTON; // no-cjk-keep: user-facing message
    }

    /** Launch refused: the executor fleet has no member inside the heartbeat
     * window, so a dispatch would wait for nobody. */
    public static String runSetNoOnlineExecutor() {
        return "本次集合运行未发起：当前没有在线执行器（心跳已超出等待窗），任务派出去也没有机器执行。请到「执行器池」页启动执行器" // no-cjk-keep: user-facing message
                + "或查看该机器的最近心跳时间，恢复在线后重新点" + RUN_SET_BUTTON; // no-cjk-keep: user-facing message
    }

    /**
     * Closure launch refused: the target references a key that no earlier hop
     * produces and the collection pool does not seed, so prefixing the chain
     * cannot fill it. The sentence names the interface, the key and the two
     * repair entries (pool value / run the producing interface first).
     */
    public static String runSetClosureVariableWithoutSource(String requestName, String key) {
        return "本次未发起：接口「" + (requestName == null ? "" : requestName) // no-cjk-keep: user-facing message
                + "」引用的变量 {{VAR:" + key + "}} 在它之前没有请求产出，集合变量里也没有这个键，带上前置接口也补不齐。" // no-cjk-keep: user-facing message
                + "请在" + API_TEST_ENTRY + "该接口集的「变量」里填入 " + key + " 的初始值，" // no-cjk-keep: user-facing message
                + "或先单独运行产出该键的接口，然后重新点" + RUN_SET_BUTTON; // no-cjk-keep: user-facing message
    }

    /**
     * Dispatch refused: a step carries a template reference whose key is absent
     * from the selected environment's parameter map or its data pool, so the
     * literal placeholder would leave for the executor and fail there with no
     * visible cause. The detail carries one guidance sentence per rejected token
     * (which variable, where to define it, what to click next).
     */
    public static String templateVariableUnresolved(String location, String detail) {
        return location + "有无法解析的模板变量，本次请求没有发出。" + detail; // no-cjk-keep: user-facing message
    }

    /**
     * Dispatch failure of one hop: the row keeps its pending status so a re-drive
     * can resend it, and the cause rides on the row — never log-only, otherwise the
     * user reads a spinner that never resolves.
     */
    public static String dispatchFailed(int hopNo, long runId, String cause) {
        String reason = cause == null || cause.isBlank() ? "原因未返回" : cause;
        if (reason.length() > ECHO_MAX) {
            reason = reason.substring(0, ECHO_MAX) + "…";
        }
        return "第 " + hopNo + FINGERPRINT_DISPATCH_FAILED + "（运行 id= " + runId + "，原因：" + reason // no-cjk-keep: user-facing message
                + "），该跳保持待执行、未被标记完成。请确认执行器在线后重新点" + RUN_SET_BUTTON
                + "，到" + RUN_HISTORY_ENTRY + "查看本轮各跳的落点";
    }

    /**
     * Hop held back because the executor fleet has no member inside the heartbeat
     * window: the request was never sent. The sentence names the missing fleet and
     * the pool page; the resume scan re-drives the hop once a member is back.
     */
    public static String executorWaitAtDispatch(int hopNo) {
        return "第 " + hopNo + " 跳暂未派发" + FINGERPRINT_EXECUTOR_WAIT // no-cjk-keep: user-facing message
                + "，请求没有发出去；请到「执行器池」页启动执行器或查看该机器最近心跳时间，" // no-cjk-keep: user-facing message
                + "执行器恢复在线后这一跳会自动续跑（也可重新点" + RUN_SET_BUTTON + "）"; // no-cjk-keep: user-facing message
    }

    public static String missingResponseRecord(long runId) {
        return "该运行的步骤快照缺少响应记录，无法比对（运行 id= " + runId + "）；请到"
                + API_TEST_ENTRY + "重新发起该运行生成完整快照后再点" + COMPARE_BUTTON
                + "；反复出现时请在" + RUN_HISTORY_ENTRY + "查看该运行步骤 1 的执行错误信息";
    }

    public static String invalidSnapshotBody(String reason) {
        return "响应快照结构非法（缺 body 字段），无法比对: " + brief(reason)
                + "；请重新发起该运行覆盖快照后再勾选记录点" + COMPARE_BUTTON
                + "；如仍失败请在" + API_TEST_ENTRY + "检查该请求的响应格式";
    }

    /**
     * No dispatch task for this run: either the run was created without an
     * environment (nothing was sent) or the dispatch row was recycled. The
     * sentence names the missing input, the page entry and the panel.
     */
    public static String exchangeNoDispatch(long runId) {
        return "该运行没有可查看的交换明细：可能未选择环境档案（未派发），或派发单已被留存清理（运行 id= "
                + runId + "）；请在" + API_TEST_ENTRY + "选中该请求并确认「环境档案」已选，重新运行后点行尾"
                + EXCHANGE_ENTRY + "查看请求与响应";
    }

    /**
     * Dispatch row exists but the executor has not recorded the step-1
     * exchange yet (still running, died, or the snapshot was cut).
     */
    public static String exchangeSnapshotMissing(long runId) {
        return "该运行的步骤 1 交换记录还没写入，暂无可查看的交换明细（运行 id= " + runId + "）；请等执行机回传完成，或重新发起该运行后点"
                + EXCHANGE_ENTRY + "；反复出现时请在" + RUN_HISTORY_ENTRY
                + "查看该运行步骤 1 的执行错误信息";
    }

    public static String requestMissing(long requestId) {
        return "API 请求不存在或已删除（请求 id= " + requestId + "）；请在" + API_TEST_ENTRY
                + "刷新接口树确认该请求；请求已删除时需重新新建请求后再发起运行";
    }

    /**
     * Draft run whose frozen payload is absent (legacy row or a hand-edited run):
     * the run never dispatched, and the sentence points at the editor action that
     * reproduces it instead of leaving a queued shell behind.
     */
    public static String draftPayloadMissing(long runId) {
        return "草稿运行缺少当前表单内容，请求没有发出去（运行 id= " + runId + "）；请回到" + API_TEST_ENTRY // no-cjk-keep: user-facing message
                + "的请求表单重新点击「运行草稿」；已保存的定义随时可用「保存并运行」按已保存内容重跑"; // no-cjk-keep: user-facing message
    }

    /** Same refusal at the create door, before a run row exists (echo the request id). */
    public static String draftPayloadMissingForRequest(Long requestId) {
        return "草稿运行缺少当前表单内容，请求没有发出去（请求 id= " // no-cjk-keep: user-facing message
                + (requestId == null ? "空" : requestId) + "）；请在" + API_TEST_ENTRY // no-cjk-keep: user-facing message
                + "的请求表单填好方法与路径后点击「运行草稿」；已保存的定义随时可用「保存并运行」按已保存内容重跑"; // no-cjk-keep: user-facing message
    }

    /**
     * Draft payload without method or path: refuse by name before assembling, so the
     * user reads which field is empty instead of receiving a broken request.
     */
    public static String draftIncomplete(long runId, String method, String urlPath) {
        String gotMethod = method == null || method.isBlank() ? "空" : method; // no-cjk-keep: user-facing message
        String gotPath = urlPath == null || urlPath.isBlank() ? "空" : brief(urlPath); // no-cjk-keep: user-facing message
        return "草稿内容不完整：请求方法「" + gotMethod + "」、请求路径「" + gotPath + "」（运行 id= " + runId // no-cjk-keep: user-facing message
                + "）；请在" + API_TEST_ENTRY + "的请求表单补齐这两项后再点「运行草稿」，或改用「保存并运行」"; // no-cjk-keep: user-facing message
    }

    /**
     * Same missing-field refusal at the preview door: nothing is dispatched, so
     * the sentence names the preview face and the repair entry instead of a run.
     */
    public static String previewIncomplete(String method, String urlPath) {
        String gotMethod = method == null || method.isBlank() ? "空" : method; // no-cjk-keep: user-facing message
        String gotPath = urlPath == null || urlPath.isBlank() ? "空" : brief(urlPath); // no-cjk-keep: user-facing message
        return "草稿内容不完整，暂不能预览将要发送的请求：请求方法「" + gotMethod + "」、请求路径「" + gotPath // no-cjk-keep: user-facing message
                + "」；请在" + API_TEST_ENTRY + "的请求表单补齐这两项后重新查看「将要发送」"; // no-cjk-keep: user-facing message
    }

    /**
     * Draft assertion row outside the judged-row grammar (wrong field name, an
     * unknown type, a missing operand): echo the row position and the exact
     * violation, then name the form area that fixes it, so the request is never
     * dispatched to fail later inside the executor with a parser error.
     */
    public static String draftAssertionRowIllegal(long runId, int position, String violation) {
        return "草稿里的第 " + position + " 条断言行不能用：" + violation // no-cjk-keep: user-facing message
                + "（运行 id= " + runId + "）；请在" + API_TEST_ENTRY // no-cjk-keep: user-facing message
                + "的请求表单「断言」区按行修改该条（每行是 type/op/expect 表单行）后重新运行草稿"; // no-cjk-keep: user-facing message
    }

    /** Draft assertions that are not a row array: same door and repair entry, echoing the value shape. */
    public static String draftAssertionsNotRows(long runId, String raw) {
        return "草稿里的断言必须按行填写（数组形如 [{...}]，本次值以「" + brief(raw) // no-cjk-keep: user-facing message
                + "」开头，运行 id= " + runId + "）；请在" + API_TEST_ENTRY // no-cjk-keep: user-facing message
                + "的请求表单「断言」区按行填写后重新运行草稿"; // no-cjk-keep: user-facing message
    }

    /** On-screen button that re-judges edited assertion rows against a stored response. */
    public static final String REJUDGE_BUTTON = "「复算断言」"; // no-cjk-keep: user-facing message

    /**
     * Re-judge asked for a run that has no stored step-1 response: there is
     * nothing to judge against, so the sentence names the run and the entry that
     * produces a snapshot instead of queueing an empty verdict.
     */
    public static String rejudgeSnapshotMissing(long runId) {
        return "该运行没有可复算的响应快照，请求没有再次发出（运行 id= " + runId // no-cjk-keep: user-facing message
                + "）；请先在" + API_TEST_ENTRY + "对同一请求点「运行」，产生响应后再点" // no-cjk-keep: user-facing message
                + REJUDGE_BUTTON + "按当前断言行复算" + "；" // no-cjk-keep: user-facing message
                + "若该记录已被留存清理，到" + RUN_HISTORY_ENTRY + "重新发起一次运行即可"; // no-cjk-keep: user-facing message
    }

    /**
     * Re-judge payload not an assertion array: echo the submitted prefix and the
     * repair entry (never a bare "invalid parameter").
     */
    public static String rejudgeAssertionsInvalid(String raw) {
        return "复算的断言行必须是数组（形如 [{...}]，本次提交以「" + brief(raw) // no-cjk-keep: user-facing message
                + "」开头）；请在" + API_TEST_ENTRY + "结果面板的「断言」区编辑断言行后重试" // no-cjk-keep: user-facing message
                + REJUDGE_BUTTON;
    }

    public static String assertDetailNotJson(String raw) {
        return "断言明细不是合法 JSON（执行器回传数组原文），当前值「" + brief(raw)
                + "」；请执行器按形如 [{...}] 的数组 JSON 回传，人工核对请在" + RUN_HISTORY_ENTRY
                + "查看该运行的错误信息后重新发起";
    }

    public static String assertDetailNotArray(String raw) {
        return "断言明细必须是数组（形如 [{...}]，本次提交以「" + brief(raw)
                + "」开头）；请执行器回传数组 JSON，人工可在" + API_TEST_ENTRY + "的"
                + RUN_HISTORY_ENTRY + "重新发起该请求生成明细";
    }

    /** Truncate an echoed raw value so the banner stays readable. */
    private static String brief(String value) {
        if (value == null || value.isBlank()) {
            return "空";
        }
        String trimmed = value.trim();
        return trimmed.length() <= ECHO_MAX ? trimmed : trimmed.substring(0, ECHO_MAX) + "…";
    }
}
