<template>
  <section class="eua-monitoring">
    <div class="tab-toolbar">
      <el-tabs v-model="deviceType" @tab-change="switchDeviceType">
        <el-tab-pane label="无人机" name="drone" />
        <el-tab-pane label="机巢" name="dock" />
      </el-tabs>
      <el-button :icon="Refresh" :loading="device.loading" @click="loadDevices">刷新</el-button>
    </div>
    <el-form :model="device.filters" label-position="top" class="filter-grid" @submit.prevent="submitDevices">
      <el-form-item label="单位编码（精确）"><el-input v-model="device.filters.unitCode" clearable maxlength="256" /></el-form-item>
      <el-form-item label="机巢 SN（精确）"><el-input v-model="device.filters.dockSn" clearable maxlength="256" /></el-form-item>
      <el-form-item label="无人机 SN（精确）"><el-input v-model="device.filters.droneSn" clearable maxlength="256" /></el-form-item>
        <el-form-item label="快照更新时间范围（服务端本地时间）" class="date-filter"><el-date-picker v-model="device.filters.range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss" :default-time="defaultTimes" /></el-form-item>
      <div class="filter-actions"><el-button type="primary" :icon="Search" native-type="submit">查询</el-button><el-button @click="resetDevices">重置</el-button></div>
    </el-form>
    <el-alert v-if="deviceValidation || device.error" :title="deviceValidation || device.error" type="error" :closable="false" />
    <div v-loading="device.loading" class="device-grid">
      <article v-for="row in device.records" :key="String(row[snKey])" class="device-card">
        <div class="card-head"><span>{{ deviceType === 'drone' ? '无人机' : '机巢' }}</span><strong>{{ row[snKey] || '—' }}</strong></div>
        <div class="metrics"><div v-for="field in metricFields(deviceType)" :key="field.key"><small>{{ field.label }}</small><b>{{ formatField(field, row[field.key]) }}</b></div></div>
        <div class="card-meta"><span>单位 {{ formatValue(row.unit_code) }}</span><span>模式 {{ formatCode(row[deviceType === 'drone' ? 'drone_mode_code' : 'dock_mode_code']) }}</span><span>更新 {{ formatField(timeField, row.update_time) }}</span></div>
        <div class="station-binding"><label>绑定变电站编码</label><el-input v-model="stationCodes[bindingKey(deviceType, row[snKey])]" placeholder="手填编码，清空保存可解除绑定" maxlength="128" clearable /><el-button :disabled="!!bindingSn" :loading="bindingSn === bindingKey(deviceType, row[snKey])" @click="saveBinding(row)">保存</el-button></div>
        <div class="card-actions"><el-button link type="primary" @click="openDetail(row, deviceType)">数据详情</el-button><el-button link type="warning" @click="openAlarms(row)">告警详情</el-button></div>
      </article>
      <el-empty v-if="!device.loading && !device.records.length" :description="device.error ? '查询失败，请刷新重试' : '暂无符合条件的设备快照'" />
    </div>
    <div class="pagination"><el-pagination :current-page="device.current" :page-size="device.size" :page-sizes="[10, 20, 50, 100]" :total="device.total" :disabled="device.loading" layout="total, sizes, prev, pager, next" @current-change="devicePage" @size-change="deviceSize" /></div>

    <el-dialog v-model="alarmVisible" title="设备历史告警" width="min(1200px, 96vw)" append-to-body class="eua-monitoring-dialog" @close="closeAlarms">
      <div class="locked-identity">{{ alarmIdentity?.type === 'dock' ? '机巢' : '无人机' }} SN：{{ alarmIdentity?.sn }} · 来源：{{ alarmIdentity?.type === 'dock' ? '机巢（1）' : '无人机（2）' }}（固定）</div>
      <el-form :model="alarm.filters" label-position="top" class="filter-grid" @submit.prevent="submitAlarms">
        <el-form-item label="单位编码（精确）"><el-input v-model="alarm.filters.unitCode" clearable maxlength="256" /></el-form-item>
        <el-form-item label="机巢 SN（精确）"><el-input v-model="alarm.filters.dockSn" :readonly="alarmIdentity?.type === 'dock'" :clearable="alarmIdentity?.type !== 'dock'" maxlength="256" /></el-form-item>
        <el-form-item label="无人机 SN（精确）"><el-input v-model="alarm.filters.droneSn" :readonly="alarmIdentity?.type === 'drone'" :clearable="alarmIdentity?.type !== 'drone'" maxlength="256" /></el-form-item>
        <el-form-item label="接收时间范围（服务端本地时间）" class="date-filter"><el-date-picker v-model="alarm.filters.range" type="datetimerange" value-format="YYYY-MM-DD HH:mm:ss" :default-time="defaultTimes" /></el-form-item>
        <el-form-item label="告警级别"><el-select v-model="alarm.filters.level" clearable><el-option v-for="(label, index) in ['通知', '提醒', '警告']" :key="index" :label="label" :value="index" /></el-select></el-form-item>
        <el-form-item label="告警来源（固定）"><el-select v-model="alarm.filters.gatewayType" disabled><el-option label="机巢" value="1" /><el-option label="无人机" value="2" /></el-select></el-form-item>
        <el-form-item label="模块"><el-select v-model="alarm.filters.module" clearable><el-option v-for="(label, index) in ['飞行任务', '设备管理', '媒体', 'HMS']" :key="index" :label="label" :value="index" /></el-select></el-form-item>
        <div class="filter-actions"><el-button type="primary" native-type="submit">查询</el-button><el-button @click="resetAlarms">重置</el-button><el-button :loading="alarm.loading" @click="loadAlarms">刷新</el-button></div>
      </el-form>
      <el-alert v-if="alarmValidation || alarm.error" :title="alarmValidation || alarm.error" type="error" :closable="false" />
      <el-table v-loading="alarm.loading" :data="alarm.records" stripe max-height="420" :empty-text="alarm.error ? '查询失败，请重试' : '暂无符合条件的历史告警'">
        <el-table-column v-for="field in tableFields('hms')" :key="field.key" :label="field.label" :min-width="field.key === 'message' ? 280 : 150" show-overflow-tooltip><template #default="scope"><el-tag v-if="field.key === 'level'" :type="levelType(scope.row.level)">{{ formatField(field, scope.row[field.key]) }}</el-tag><span v-else>{{ formatField(field, scope.row[field.key]) }}</span></template></el-table-column>
        <el-table-column label="操作" width="90" fixed="right"><template #default="scope"><el-button link type="primary" @click="openDetail(scope.row, 'hms')">详情</el-button></template></el-table-column>
      </el-table>
      <div class="pagination"><el-pagination :current-page="alarm.current" :page-size="alarm.size" :page-sizes="[10, 20, 50, 100]" :total="alarm.total" :disabled="alarm.loading" layout="total, sizes, prev, pager, next" @current-change="alarmPage" @size-change="alarmSize" /></div>
    </el-dialog>

    <el-dialog v-model="detailVisible" :title="detailTitle" width="min(900px, 94vw)" append-to-body class="eua-monitoring-dialog">
      <div v-if="detailType !== 'hms'" class="metric-strip"><div v-for="field in metricFields(detailType)" :key="field.key"><small>{{ field.label }}</small><strong>{{ formatField(field, selected?.[field.key]) }}</strong></div></div>
      <section v-for="group in detailGroups(detailType)" :key="group.title" class="detail-group"><h3>{{ group.title }}</h3><dl><template v-for="field in group.fields" :key="field.key"><dt>{{ field.label }}</dt><dd>{{ formatField(field, selected?.[field.key]) }}</dd></template></dl></section>
    </el-dialog>
  </section>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage } from 'element-plus'
import { bindingKey, buildBinding, buildDeviceAlarmQuery, buildDeviceQuery, createTabState, detailGroups, emptyFilters, formatCode, formatField, formatValue, invalidateTab, loadTab, metricFields, tableFields } from './eua-monitoring-model'
import { getEuaDevicesPage, getEuaHmsPage, saveEuaDeviceBinding } from '/@/api/eua-monitoring'
import type { DeviceIdentity, DeviceType, EuaRow, Field, Filters, TabKey } from './eua-monitoring-model'

const deviceType = ref<DeviceType>('drone')
const devices = reactive({ drone: createTabState(), dock: createTabState() })
const device = computed(() => devices[deviceType.value])
const snKey = computed(() => deviceType.value === 'drone' ? 'drone_sn' : 'dock_sn')
const deviceValidation = ref('')
const alarm = reactive(createTabState())
const alarmIdentity = ref<DeviceIdentity | null>(null)
const alarmVisible = ref(false)
const alarmValidation = ref('')
const selected = ref<EuaRow | null>(null)
const detailVisible = ref(false)
const detailType = ref<TabKey>('drone')
const detailTitle = computed(() => ({ drone: '无人机数据详情', dock: '机巢数据详情', hms: '历史告警详情' }[detailType.value]))
const defaultTimes = [new Date(2000, 0, 1), new Date(2000, 0, 1, 23, 59, 59)]
const timeField: Field = { key: 'update_time', label: '更新时间', kind: 'time' }
const stationCodes = reactive<Record<string, string>>({})
const bindingSn = ref('')
const copyFilters = (filters: Filters): Filters => ({ ...filters, range: [...(filters.range || [])] })

function loadDevices () {
  const target = device.value
  try {
    const query = buildDeviceQuery(target.applied, target.current, target.size, deviceType.value)
    const type = deviceType.value
    const key = type === 'drone' ? 'drone_sn' : 'dock_sn'
    return loadTab(target, async () => {
      const generation = target.generation
      const page = await getEuaDevicesPage(query)
      if (generation === target.generation) page.records.forEach(row => { stationCodes[bindingKey(type, row[key])] = row.station_code || '' })
      return page
    })
  } catch (error) { deviceValidation.value = (error as Error).message }
}
async function saveBinding (row: EuaRow) {
  if (bindingSn.value) return
  const type = deviceType.value
  const sn = String(row[snKey.value] || '')
  const key = bindingKey(type, sn)
  try {
    const payload = buildBinding({ type, sn }, stationCodes[key] || '')
    bindingSn.value = key
    await saveEuaDeviceBinding(payload)
    row.station_code = payload.stationCode
    ElMessage.success('变电站编码保存成功')
  } catch (error) { ElMessage.error((error as Error).message || '绑定变电站编码失败，请重试') } finally { bindingSn.value = '' }
}
function submitDevices () {
  try {
    buildDeviceQuery(device.value.filters, 1, device.value.size, deviceType.value)
    device.value.applied = copyFilters(device.value.filters)
    device.value.current = 1
    deviceValidation.value = ''
    loadDevices()
  } catch (error) { deviceValidation.value = (error as Error).message }
}
function resetDevices () { device.value.filters = emptyFilters(); submitDevices() }
function switchDeviceType () {
  invalidateTab(devices[deviceType.value === 'drone' ? 'dock' : 'drone'])
  deviceValidation.value = ''
  detailVisible.value = false
  alarmVisible.value = false
  closeAlarms()
  loadDevices()
}
function devicePage (page: number) { device.value.current = page; loadDevices() }
function deviceSize (size: number) { device.value.size = size; device.value.current = 1; loadDevices() }
function openDetail (row: EuaRow, type: TabKey) { selected.value = row; detailType.value = type; detailVisible.value = true }
function lockedFilters (): Filters {
  const filters = emptyFilters()
  if (alarmIdentity.value) {
    const { type, sn } = alarmIdentity.value
    filters[type === 'dock' ? 'dockSn' : 'droneSn'] = sn
    filters.gatewayType = type === 'dock' ? '1' : '2'
  }
  return filters
}
function openAlarms (row: EuaRow) {
  const sn = row[snKey.value]
  if (!sn) return
  invalidateTab(alarm)
  alarm.records = []
  alarm.total = 0
  alarmIdentity.value = { type: deviceType.value, sn: String(sn) }
  alarmVisible.value = true
  resetAlarms()
}
function loadAlarms () {
  if (!alarmIdentity.value || !alarmVisible.value) return
  try {
    const query = buildDeviceAlarmQuery(alarm.applied, alarm.current, alarm.size, alarmIdentity.value)
    return loadTab(alarm, () => getEuaHmsPage(query))
  } catch (error) { alarmValidation.value = (error as Error).message }
}
function submitAlarms () {
  if (!alarmIdentity.value) return
  try {
    buildDeviceAlarmQuery(alarm.filters, 1, alarm.size, alarmIdentity.value)
    alarm.applied = copyFilters(alarm.filters)
    alarm.current = 1
    alarmValidation.value = ''
    loadAlarms()
  } catch (error) { alarmValidation.value = (error as Error).message }
}
function resetAlarms () { alarm.filters = lockedFilters(); submitAlarms() }
function closeAlarms () { invalidateTab(alarm); alarm.records = []; alarm.total = 0 }
function alarmPage (page: number) { alarm.current = page; loadAlarms() }
function alarmSize (size: number) { alarm.size = size; alarm.current = 1; loadAlarms() }
function levelType (level: number | null) { return level === 2 ? 'danger' : level === 1 ? 'warning' : 'info' }
onMounted(loadDevices)
onBeforeUnmount(() => { invalidateTab(devices.drone); invalidateTab(devices.dock); invalidateTab(alarm) })
</script>

<style scoped lang="scss">
.eua-monitoring {
  --el-bg-color: #10243c; --el-bg-color-overlay: #17304b; --el-fill-color-blank: #10243c;
  --el-fill-color-light: #183550; --el-fill-color-lighter: #132d48;
  --el-text-color-primary: #e0edff; --el-text-color-regular: #b9cce4; --el-text-color-secondary: #8ea9c7;
  --el-border-color: #2c4d6e; --el-border-color-light: #284663;
  height: 100%; min-height: 0; overflow: auto; padding: 16px 24px 28px; box-sizing: border-box;
  color: #dbeaff; background: radial-gradient(ellipse at 90% 0, #173a62, transparent 45%), #09192d;
}
.tab-toolbar { display: flex; justify-content: space-between; align-items: center; gap: 20px; }
.device-grid { display: grid; grid-template-columns: repeat(auto-fill, minmax(290px, 1fr)); gap: 16px; min-height: 220px; }
.device-card { background: linear-gradient(145deg, #173b60, #10243c); border: 1px solid #2b5a84; border-radius: 14px; padding: 20px; box-shadow: 0 10px 28px #0004; }
.card-head { display: flex; flex-direction: column; gap: 10px; border-bottom: 1px solid #2d5272; padding-bottom: 14px;
  span { color: #72c4ff; font-size: 11px; letter-spacing: 1px; } strong { overflow-wrap: anywhere; font-size: 18px; }
}
.metrics { display: grid; grid-template-columns: 1fr 1fr; gap: 18px; margin: 20px 0;
  small { color: #8eaccb; font-size: 12px; } b { display: block; color: #eef7ff; font-size: 22px; margin-top: 6px; overflow-wrap: anywhere; }
}
.card-meta { display: flex; flex-direction: column; color: #91adcc; font-size: 12px; gap: 8px; overflow-wrap: anywhere; }
.station-binding { display: flex; flex-wrap: wrap; gap: 8px; margin-top: 16px; label { width: 100%; } .el-input { flex: 1; } }
.card-actions { display: flex; justify-content: flex-end; gap: 12px; border-top: 1px solid #2d5272; padding-top: 14px; margin-top: 18px; }
:deep(.el-tabs__item) { color: #9dbad9; } :deep(.el-tabs__item.is-active) { color: #69b8ff; }
</style>

<style lang="scss">
.eua-monitoring, .eua-monitoring-dialog {
  .filter-grid { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 0 16px; }
  .date-filter { grid-column: span 2; }
  .el-select, .el-date-editor { width: 100%; box-sizing: border-box; }
  .el-form-item__label { color: #a7c2df; font-size: 12px; }
  .filter-actions { display: flex; align-items: flex-end; padding-bottom: 18px; }
  .data-note { color: #91adcc; font-size: 12px; line-height: 1.8; }
  .pagination { display: flex; justify-content: flex-end; overflow-x: auto; padding-top: 20px; }
  .el-alert { margin-bottom: 12px; }
  @media (max-width: 1000px) { .filter-grid { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
  @media (max-width: 650px) { .filter-grid { grid-template-columns: 1fr; } .date-filter { grid-column: span 1; } }
}
.eua-monitoring-dialog.el-dialog {
  --el-bg-color: #10243c; --el-bg-color-overlay: #17304b; --el-fill-color-blank: #10243c;
  --el-fill-color-light: #183550; --el-fill-color-lighter: #132d48; --el-fill-color: #17304b;
  --el-text-color-primary: #e0edff; --el-text-color-regular: #b9cce4; --el-text-color-secondary: #8ea9c7;
  --el-border-color: #2c4d6e; --el-border-color-light: #284663; --el-border-color-lighter: #203d59;
  background: linear-gradient(145deg, #142f4d, #0c2036); color: #deebfc; border: 1px solid #305679; border-radius: 14px;
  .el-dialog__title { color: #e0edff; } .el-dialog__header { border-bottom: 1px solid #294b69; padding-bottom: 16px; }
  .el-table { --el-table-header-bg-color: #193b5c; --el-table-tr-bg-color: #10243c; --el-table-row-hover-bg-color: #1d4266; --el-table-border-color: #23415e; }
  .locked-identity { color: #72c4ff; background: #173b60; padding: 14px; border-radius: 8px; overflow-wrap: anywhere; }
  .metric-strip { display: grid; grid-template-columns: repeat(4, minmax(0, 1fr)); gap: 12px;
    > div { background: #173b60; border: 1px solid #2b587d; border-radius: 10px; padding: 18px; }
    small { color: #8eaccb; } strong { display: block; color: #f0f7ff; font-size: 24px; margin-top: 10px; overflow-wrap: anywhere; }
  }
  .detail-group { margin-top: 22px; h3 { color: #72c4ff; font-size: 15px; border-bottom: 1px solid #294b69; padding-bottom: 10px; }
    dl { display: grid; grid-template-columns: 170px minmax(0, 1fr); }
    dt, dd { margin: 0; padding: 12px; border-bottom: 1px solid #213e5a; overflow-wrap: anywhere; white-space: pre-wrap; }
    dt { color: #94b2d0; } dd { color: #e0edff; }
  }
  @media (max-width: 650px) { .metric-strip { grid-template-columns: 1fr 1fr; } .detail-group dl { grid-template-columns: 120px minmax(0, 1fr); } }
}
</style>
