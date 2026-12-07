const assert = require('node:assert/strict')
const fs = require('node:fs')
const ts = require('typescript')
const sfc = require('@vue/compiler-sfc')
const read = path => fs.readFileSync(path, 'utf8')
function evaluate (source, imports) {
  const code = ts.transpileModule(source, { compilerOptions: { target: ts.ScriptTarget.ES2020, module: ts.ModuleKind.CommonJS } }).outputText
  const exports = {}
  new Function('exports', 'require', code)(exports, id => {
    if (id in imports) return imports[id]
    throw new Error('unexpected import ' + id)
  })
  return exports
}
function compile (path) {
  const { descriptor, errors } = sfc.parse(read(path), { filename: path })
  assert.deepEqual(errors, [])
  const script = sfc.compileScript(descriptor, { id: 'check' })
  assert.deepEqual(sfc.compileTemplate({ id: 'check', filename: path, source: descriptor.template.content, compilerOptions: { bindingMetadata: script.bindings } }).errors, [])
}
for (const path of [
  'src/components/task/waylineVideo.vue',
  'src/components/tsaPanel.vue',
  'src/components/livestream-others-debug.vue',
  'src/components/livestream-dock-debug.vue',
  'src/components/livestream-others.vue',
  'src/pages/page-web/projects/livestream.vue'
]) compile(path)

const source = sfc.parse(read('src/components/task/waylineVideo.vue')).descriptor.scriptSetup.content
const storage = new Map([['workspace_id', 'workspace-1']])
global.localStorage = { getItem: key => storage.get(key), setItem: (key, value) => storage.set(key, value) }
const route = { query: { dock_sn: 'dock-1', job_id: 'job-1' } }
const commits = []
const store = { state: { osdVisible: { gateway_sn: 'dock-1', payloads: [] }, deviceState: {} }, commit: (...args) => commits.push(args) }
const commands = []
let status = 2; let dispose
const api = { UpdateTaskStatus: { Suspend: 0, Resume: 1 }, getWaylineJobs: async () => ({ code: 0, data: { list: [{ job_id: 'job-2', dock_sn: 'dock-1', status: 2 }, { job_id: 'job-1', dock_sn: 'dock-1', status }] } }), updateTaskStatus: async (w, body) => { commands.push(body); status = body.status === 0 ? 6 : 2; return { code: 0 } } }
const component = evaluate(source + '\nexport { changeTask, getPlans, actionLabel, dockMatches }', {
  vue: { ...require('vue'), watch () {}, onMounted () {}, onBeforeUnmount: fn => { dispose = fn } },
  'vue-router': { useRoute: () => route },
  'element-plus': { ElMessageBox: { confirm: async () => {} }, ElMessage: { success () {}, warning () {} } },
  '/@/api/wayline': api,
  '/@/types/task': { TaskStatus: { Carrying: 2, Paused: 6 } },
  '/@/store': { useMyStore: () => store },
  '/@/store/osd': {},
  '/@/types': { ELocalStorageKey: { WorkspaceId: 'workspace_id' }, EDeviceTypeName: { Dock: 1 } },
  '/@/types/device': { EModeCode: { Disconnected: 0 } },
  '/@/components/task/use-task-ws-event': { useTaskWsEvent () {} },
  '/@/api/http/config': { CURRENT_CONFIG: { constructionOnly: true } },
  '/@/components/cloudRenderer/cloudRendererConfig': {}
})
async function main () {
  try {
    await component.getPlans()
    assert.equal(component.dockMatches.value, true)
    assert.equal(component.actionLabel.value, '暂停航线')
    await component.changeTask()
    assert.equal(component.actionLabel.value, '继续航线')
    await component.changeTask()
    status = 3
    await component.changeTask()
    assert.equal(component.actionLabel.value, '')
    assert.deepEqual(commands, [{ job_id: 'job-1', status: 0 }, { job_id: 'job-1', status: 1 }])
  } finally { dispose() }

  route.query = { dock_sn: 'wrong', job_id: 'job-1' }
  let mismatchDispose
  const mismatch = evaluate(source + '\nexport { getPlans, dockMatches, actionLabel }', {
    vue: { ...require('vue'), watch () {}, onMounted () {}, onBeforeUnmount: fn => { mismatchDispose = fn } },
    'vue-router': { useRoute: () => route },
    'element-plus': { ElMessageBox: { confirm: async () => {} }, ElMessage: { success () {}, warning () {} } },
    '/@/api/wayline': api,
    '/@/types/task': { TaskStatus: { Carrying: 2, Paused: 6 } },
    '/@/store': { useMyStore: () => store },
    '/@/store/osd': {},
    '/@/types': { ELocalStorageKey: { WorkspaceId: 'workspace_id' }, EDeviceTypeName: { Dock: 1 } },
    '/@/types/device': { EModeCode: { Disconnected: 0 } },
    '/@/components/task/use-task-ws-event': { useTaskWsEvent () {} },
    '/@/api/http/config': { CURRENT_CONFIG: { constructionOnly: true } },
    '/@/components/cloudRenderer/cloudRendererConfig': {}
  })
  try {
    await mismatch.getPlans()
    assert.equal(mismatch.dockMatches.value, false)
    assert.equal(mismatch.actionLabel.value, '')
  } finally { mismatchDispose() }

  const video = read('src/components/task/waylineVideo.vue')
  const live = read('src/pages/page-web/projects/livestream.vue')
  assert.match(video, /const cloudRendererEnabled = computed\(\(\) => false\)/)
  assert.match(live, /const constructionMode = true/)
  assert.match(read('src/components/tsaPanel.vue'), /query: \{ dock_sn: device.gateway.sn \}/)
  const config = read('public/config.js')
  assert.match(config, /constructionOnly:\s*false/)
  console.log('PASS Longyuan console migration: 6 SFCs compiled, scoped pause/resume, dock mismatch guard, constructionOnly kept local.')
}
main().catch(e => { console.error(e); process.exitCode = 1 })
