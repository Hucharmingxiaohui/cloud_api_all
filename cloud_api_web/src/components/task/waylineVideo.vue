<template>
    <div class="container">
        <div v-if="!dockMatches" role="alert">当前选中的机巢与任务不一致，请返回计划重新打开控制台。</div>
        <div v-else class="main-box">
            <!-- 左侧区域，分为两部分：视频流和地图 -->
            <div class="box-left">
                <div class="nav">
                    <img class="thumbnail_1" referrerpolicy="no-referrer" src="../../assets/v4/nav-icon.png" />
                    <span class="text_9">控制台</span>
                </div>
                <div class="title">
                    <div class="text-box"> 机场监控</div>
                    <div class="camera-switch">
                        <span class="camera-switch-label">机场监视</span>
                        <a-switch v-model:checked="dockCameraInside" size="small" checked-children="内" un-checked-children="外"
                            :loading="cameraSwitching" :disabled="!dockVideoSn" @change="onDockCameraChange" />
                    </div>
                </div>

                <div class="video-section">
                    <LivestreamDock v-if="dockVideoSn" :key="dockVideoSn" :sn="dockVideoSn" :deviceInfo="deviceInfo"
></LivestreamDock>
                </div>

                <div class="title">
                    <div class="text-box"> 航线监控</div>
                </div>

                <div class="map-section">
                    <div v-if="cloudRendererEnabled" title="地图切换" class="map-switch" @click="isFlatMap = !isFlatMap"><el-icon><Switch /></el-icon></div>
                    <div class="map-renderer-box">
                       <OutdoorRenderer v-if="cloudRendererEnabled && !isFlatMap && isMounted" />
                       <waylinePanel v-if="isFlatMap && isMounted" />
                    </div>

                </div>
            </div>

            <!-- 中间内容区域 -->
            <div class="box-middle">
                <div class="nav-middle">
                    <div class="nav-title">
                        无人机直播
                    </div>
                </div>

                <div class="uav-video">
                    <LivestreamOthers v-if="droneVideoSn" ref="droneLivestream" :key="droneVideoSn" :sn="droneVideoSn"  :deviceInfo="deviceInfo"></LivestreamOthers>
                </div>

                <div class="task-name">
                    <div class="task-meta">
                        <span style="color: aliceblue; font-size: 14px; font-weight: 500;">任务名称</span>
                        <span style="color:aliceblue; font-size: 14px;"> {{ taskInfo.job_name ? taskInfo.job_name : '---' }}</span>
                    </div>
                    <div class="task-meta">
                        <span style="color: aliceblue; font-size: 14px; font-weight: 500;">执行时间</span>
                        <span style="color:aliceblue; font-size: 14px;">{{ taskInfo.execute_time  ? taskInfo.execute_time : '---' }}</span>
                    </div>
                    <div class="task-meta task-route-meta">
                        <span style="color: aliceblue; font-size: 14px; font-weight: 500;">航线名称</span>
                        <div class="task-route-value">
                            <span>{{ taskInfo.file_name  ?  taskInfo.file_name : '---' }}</span>
                            <button v-if="actionLabel" type="button" class="task-action" :disabled="changing" @click="changeTask">{{ changing ? '处理中' : actionLabel }}</button>
                        </div>
                    </div>
                </div>
            </div>

            <!-- 右侧内容区域 -->
            <div class="box-right">
                <div class="nav">
                    <img class="thumbnail_1" referrerpolicy="no-referrer" src="../../assets/v4/nav-icon.png" />
                    <span class="text_9">设备信息</span>
                </div>
                <div class="tab-box">
                    <div class="tab" :class="{ active: activeRightTab === 'status' }" @click="switchRightTab('status')">
                        设备状态
                    </div>
                    <div class="tab" :class="{ active: activeRightTab === 'maintenance' }"
                        @click="switchRightTab('maintenance')">
                        设备运维
                    </div>
                </div>
                <div style="height: calc(100vh - 210px); overflow-y: auto;">
                <div class="upper-part" v-if="activeRightTab === 'status'">
                    <deviceState :deviceInfo="deviceInfo" :droneSn="droneVideoSn" />
                    <droneControlPanel :sn="osdVisible.gateway_sn" :deviceInfo="deviceInfo" :payloads="osdVisible.payloads" :switch-live-lens="switchDroneLiveLens" />

                </div>

                <div class="maintenance-section" v-if="activeRightTab === 'maintenance'"></div>

                <div v-if="activeRightTab === 'maintenance'">
                    <droneSetting :sn="osdVisible.gateway_sn" :deviceInfo="deviceInfo" />
                    <DockControlPanel :sn="osdVisible.gateway_sn"  :deviceInfo="deviceInfo" @close-control-panel="onCloseControlPanel">
                    </DockControlPanel>
                </div>
                </div>
            </div>
        </div>
    </div>
</template>

<script setup lang="ts">
import { ref, computed, reactive, watch, onMounted, onBeforeUnmount, defineAsyncComponent } from 'vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { TaskStatus } from '/@/types/task'
import { getNowTaskApi, getWaylineJobs, updateTaskStatus, UpdateTaskStatus } from '/@/api/wayline'
import type { Task } from '/@/api/wayline'
import { useMyStore } from '/@/store'
import { selectControlOsd } from '/@/store/osd'
import { useTaskWsEvent } from '/@/components/task/use-task-ws-event'
import { ELocalStorageKey, EDeviceTypeName } from '/@/types'
import {
  DeviceOsd, DeviceStatus, DockOsd, EGear, EModeCode, GatewayOsd, EDockModeCode,
  NetworkStateQualityEnum, NetworkStateTypeEnum, RainfallEnum, DroneInDockEnum
} from '/@/types/device'
import { useRoute } from 'vue-router'
import waylinePanel from '/@/components/g-map/showLineAtPlan.vue'
import LivestreamDock from '/@/components/livestream-dock-debug.vue'
import { switchDockCamera } from '/@/api/manage'
import LivestreamOthers from '/@/components/livestream-others-debug.vue'
import droneControlPanel from '/@/components/devices/drone_control/drone-control.vue'
import deviceState from '/@/components/devices/drone_control/device_state.vue'
import droneSetting from '/@/components/devices/drone_control/dock-setting.vue'
import DockControlPanel from '/@/components/devices/drone_control/dock-control.vue'
import OutdoorRenderer from '/@/components/cloudRenderer/OutdoorRenderer.vue'

const cloudRendererEnabled = computed(() => false)
const isFlatMap = ref(!cloudRendererEnabled.value) // 是否二维地图
watch(cloudRendererEnabled, enabled => { if (!enabled) isFlatMap.value = true })
const isMounted = ref(false) // 是否已经完成初始化

const body = {
  page: 1,
  total: 0,
  page_size: 100
}
const str: string = '--'
const store = useMyStore()
const workspaceId = ref(localStorage.getItem(ELocalStorageKey.WorkspaceId)!)
const route = useRoute()
const deviceInfo = reactive({
  gateway: {
    capacity_percent: str,
    transmission_signal_quality: str,
  } as GatewayOsd,
  dock: {

  } as DockOsd,
  device: {
    gear: -1,
    mode_code: EModeCode.Disconnected,
    height: str,
    home_distance: str,
    horizontal_speed: str,
    vertical_speed: str,
    wind_speed: str,
    wind_direction: str,
    elevation: str,
    position_state: {
      gps_number: str,
      is_fixed: 0,
      rtk_number: str
    },
    battery: {
      capacity_percent: str,
      landing_power: str,
      remain_flight_time: 0,
      return_home_power: str,
    },
    latitude: 0,
    longitude: 0,
  } as DeviceOsd
})
const osdVisible = computed(() => {
  return store?.state.osdVisible
})
const dockVideoSn = computed(() => osdVisible.value.gateway_sn || deviceInfo.gateway?.sn || deviceInfo.dock?.sn || osdVisible.value.sn)
// 机场监视开关：开=机场内视频流，关=机场外视频流
const dockCameraInside = ref(true)
const cameraSwitching = ref(false)
// 机场舱内、舱外都是机场自身相机，不依赖无人机是否开机
async function onDockCameraChange (checked: boolean | string | number) {
  const inside = checked === true
  const dockSn = dockVideoSn.value
  if (!dockSn) {
    dockCameraInside.value = !inside
    ElMessage.warning('未获取到机场SN')
    return
  }
  cameraSwitching.value = true
  try {
    const res = await switchDockCamera(dockSn, inside ? { inside: '0' } : { outside: '1' })
    const result = res.data
    if (res.code !== 0 || !result?.success) {
      ElMessage.warning(result?.message || res.message || '视频流切换失败')
      return
    }
    // 只下发 MQTT 切换镜头，画面由机场自行切换，这里不触碰推流与拉流
    dockCameraInside.value = inside
    ElMessage.success(result.message || (inside ? '已切换为机场舱内视频' : '已切换为机场舱外视频'))
  } catch (error: any) {
    ElMessage.error(error?.message || '视频流切换失败')
  } finally {
    cameraSwitching.value = false
  }
}

const droneVideoSn = computed(() => deviceInfo.dock?.basic_osd?.sub_device?.device_sn || deviceInfo.device?.device_sn || (!osdVisible.value.is_dock ? osdVisible.value.sn : ''))
const droneLivestream = ref<InstanceType<typeof LivestreamOthers> | null>(null)
async function switchDroneLiveLens (payloadIndex: string, lens: string) {
  if (!droneLivestream.value) throw new Error('无人机直播未开启')
  await droneLivestream.value.switchLiveLens(lens, payloadIndex)
}
const taskInfo = reactive({
  file_id: '',
  job_name: '',
  execute_time: '',
  file_name: '',
  waylineId: ''

})
const plansData = reactive({ data: [] as Task[] })
const scoped = computed(() => route.query.dock_sn !== undefined || route.query.job_id !== undefined)
const dockMatches = computed(() => !scoped.value || (!!route.query.dock_sn && route.query.dock_sn === osdVisible.value.gateway_sn))
const selectedTask = computed(() => {
  if (!dockMatches.value) return undefined
  const candidates = plansData.data.filter(task => task.dock_sn === osdVisible.value.gateway_sn && !task.transfer_history)
  if (route.query.job_id) return candidates.find(task => task.job_id === route.query.job_id)
  const active = candidates.filter(task => [TaskStatus.Carrying, TaskStatus.Paused].includes(task.status))
  return active.length === 1 ? active[0] : undefined
})
const actionLabel = computed(() => selectedTask.value?.status === TaskStatus.Carrying ? '暂停航线' : selectedTask.value?.status === TaskStatus.Paused ? '继续航线' : '')
const changing = ref(false)
let requestVersion = 0
let refreshTimer: ReturnType<typeof setTimeout>
let disposed = false
async function changeTask () {
  const task = selectedTask.value; const label = actionLabel.value
  if (!task || !label || changing.value) return
  changing.value = true
  try {
    try { await ElMessageBox.confirm(`确定要对“${task.job_name}”${label}吗？`, label) } catch { return }
    await getPlans()
    if (disposed || selectedTask.value?.job_id !== task.job_id || actionLabel.value !== label) { if (!disposed) ElMessage.warning('任务状态已变化，请核对后再操作'); return }
    const result = await updateTaskStatus(workspaceId.value, { job_id: task.job_id, status: task.status === TaskStatus.Carrying ? UpdateTaskStatus.Suspend : UpdateTaskStatus.Resume })
    if (!disposed) result.code === 0 ? ElMessage.success(`${label}指令已提交`) : ElMessage.error(result.message || `${label}失败`)
  } catch { if (!disposed) ElMessage.error('操作结果未确认，请核对任务状态') } finally { if (!disposed) await getPlans(); changing.value = false }
}
function displayTask (task?: Task) {
  taskInfo.execute_time = task?.begin_time || ''; taskInfo.job_name = task?.job_name || ''; taskInfo.file_name = task?.file_name || ''; taskInfo.waylineId = task?.file_id || ''
  if (task) store.commit('SET_SELECT_WAYLINE_INFO', task.file_id)
}

// 获取当前的任务信息
useTaskWsEvent({
  onTaskProgressWs
})
// 设备任务执行进度更新
function onTaskProgressWs (data) {
  const { bid, output } = data
  if (output && !scoped.value) {
    const { status, progress } = output || {}
    const taskItem = plansData.data.find(task => task.job_id === bid)
    if (taskItem) displayTask(taskItem)
  }
}

async function getPlans () {
  const version = ++requestVersion
  clearTimeout(refreshTimer)
  try {
    const res = await getWaylineJobs(workspaceId.value, { ...body, dockSn: osdVisible.value.gateway_sn || (scoped.value ? route.query.dock_sn : '') })
    if (version === requestVersion) plansData.data = res.code === 0 ? res.data.list : []
  } catch { if (version === requestVersion) plansData.data = [] } finally {
    if (version === requestVersion) {
      displayTask(selectedTask.value)
      refreshTimer = setTimeout(getPlans, 5000)
    }
  }
}
async function getNowTask () {
  try {
    const res = await getNowTaskApi()
    if (res.code !== 0) {
      return
    }
    taskInfo.execute_time = res.data.executeTime
    taskInfo.job_name = res.data.jobEntityName
    taskInfo.file_name = res.data.waylineName
    taskInfo.waylineId = res.data.waylineId

    const waylineId = store.state.waylineInfo
    waylineId.id = taskInfo.waylineId
    store.commit('SET_SELECT_WAYLINE_INFO', waylineId)
  } catch (error) {

  }
}

const current_sub = ref('') // 当前变电站
onMounted(() => {
  isMounted.value = true
  // 从 localStorage 恢复 osdVisible，使 deviceInfo 能够持续接收更新
  const savedOsdInfo = localStorage.getItem('osdInfo')
  if (savedOsdInfo) {
    try {
      const osdData = JSON.parse(savedOsdInfo)
      store.commit('SET_OSD_VISIBLE_INFO', osdData)
    } catch (error) {
      console.warn('Restore osdInfo failed:', error)
    }
  }

  getPlans()
})
onBeforeUnmount(() => { disposed = true; requestVersion++; clearTimeout(refreshTimer) })
// 左侧视频流切换标签
const activeTab = ref('load') // 默认选中负载直播标签

watch(() => selectControlOsd(store.state.deviceState, osdVisible.value), data => {
  deviceInfo.gateway = data.gateway
  deviceInfo.dock = data.dock || {} as DockOsd
  deviceInfo.device = data.device
}, {
  deep: true,
  immediate: true,
  flush: 'sync'
})

// 右侧标签切换
const activeRightTab = ref('status') // 默认选中设备状态标签

function switchTab (tab) {
  activeTab.value = tab
}

function switchRightTab (tab) {
  activeRightTab.value = tab
}
// 接入地图==============================

</script>

<style lang="scss" scoped>
.container {
    width: 100%;
    padding: 10px;
    display: flex;
    flex-direction: column;
}

.main-box {
    display: flex;
    height: 100vh;
}

.box-left {
    background: rgba(59, 116, 255, 0.15);
    width: 30%;
    padding: 10px 0;
    height: calc(100vh - 120px);
    display: flex;
    flex-direction: column;
    overflow-y: hidden;
}
.nav{
    height: 28px;
    background: url('/@/assets/v4/livestream-nav.png') 100% no-repeat;
    background-size: 100% 100%;
    width: 100%;
    // z-index: 1000;
    display: flex;
    align-items: center;
    padding-bottom: 5px;
    flex-shrink: 0;
    .thumbnail_1{
    }
    .text_9 {

        // width: 40px;
        // height: 15px;
        // overflow-wrap: break-word;
        // color: rgba(255, 255, 255, 1);
        // font-size: 24px;
        // letter-spacing: 1.047272801399231px;
        // font-family: Google Sans-Medium;
        // font-weight: 500;
        // text-align: left;
        // white-space: nowrap;
        // line-height: 12px;
        // margin: 7px 0 5px 13px;
        background-image: linear-gradient(
            180deg,
            rgba(255, 255, 255, 1) 0,
            rgba(192, 228, 255, 1) 100%
        );
        width: 200px;
        height: 25px;
        overflow-wrap: break-word;
        color: #fff;
        font-size: 24px;
        font-family: YouSheBiaoTiHei-Regular;
        font-weight: normal;
        text-align: left;
        white-space: nowrap;
        line-height: 24px;
        -webkit-background-clip: text;
        -webkit-text-fill-color: transparent;
        margin: 7px 0 5px 7px;
    }
}
.nav-middle{
    background: url('/@/assets/v4/debug_icon2.png') 100% no-repeat;
    background-size: 100% 100%;
    width: 100%;
    height: 40px;
    display: flex;
    justify-content: space-between; /* 两侧元素之间的空间平均分配 */
    align-items: center;
    .nav-title{
        margin-left: 40px;
        margin-bottom: 3px;
        color: #fff;
        font-size: 24px;
        font-weight: bold;
        white-space: nowrap;
        overflow-wrap: break-word;

        background-image: linear-gradient(
            180deg,
            rgba(255, 255, 255, 1) 0,
            rgba(192, 228, 255, 1) 100%
        );
        width: 200px;
        height: 25px;
        font-family: YouSheBiaoTiHei-Regular;
        font-weight: normal;
        text-align: left;
        line-height: 24px;
        -webkit-background-clip: text;
        -webkit-text-fill-color: transparent;

    }
    // overflow-wrap: break-word;
    // color:#fff ;
    // font-size: 20px;
    // font-family: YouSheBiaoTiHei-Regular;
    // font-weight: normal;
    // text-align: left;
    // white-space: nowrap;
    // line-height: 20px;
    // -webkit-background-clip: text;
    // -webkit-text-fill-color: transparent;
}
.uav-video{
    margin: 10px;
    height: calc(100% - 210px);
}
.video-section {
    height: 35%;
    min-height: 140px;
    margin: 5px 10px 0 10px;
    border: 1px solid #51658A;
    flex-shrink: 0;
}
.title{
    height: 28px;
    background: url('../../assets/v4/debug_icon.png')
    100% no-repeat;
    background-size: 100% 100%;
    margin: 8px 10px 5px 10px;
    flex-shrink: 0;
    display: flex;
    align-items: center;
    justify-content: space-between;
    .camera-switch {
        display: flex;
        align-items: center;
        column-gap: 6px;
        margin-right: 8px;
        .camera-switch-label {
            color: #ffffff;
            font-size: 13px;
        }
    }
    .text-box {
        background-image: linear-gradient(
            180deg,
            rgba(255, 255, 255, 1) 0,
            rgba(192, 228, 255, 1) 100%
        );
        width: 88px;
        height: 25px;
        overflow-wrap: break-word;
        color: #fff;
        font-size: 20px;
        font-family: YouSheBiaoTiHei-Regular;
        font-weight: normal;
        text-align: left;
        white-space: nowrap;
        line-height: 20px;
        -webkit-background-clip: text;
        -webkit-text-fill-color: transparent;
        margin: 1px 0 0 43px;
    }
    // border-bottom:1px solid #ccccccd3;
}
// .title {
//     font-size: 18px;
//     font-weight: bold;
//     margin-bottom: 1px;
//     color: #fff;
//     text-shadow: none;
//     /* 去掉文本阴影 */
//     box-shadow: none;
//     /* 去掉元素周围的阴影 */
// }

.video-player {
    width: 100%;
    height: 100%;
    object-fit: cover;
}

.map-section {
    height: 48%;
    // width: 100%;
    // margin-bottom: 8%;
    margin: 5px 10px 0 10px;
    padding: 2px;
    border: 1px solid #51658A;
    position: relative;
    overflow: hidden;
    .map-switch{
        position: absolute;
        right: 30px;
        top: 20px;
        color: rgb(17, 193, 224);
        font-size: 20px;
        height: 30px;
        width: 30px;
        border-radius: 50%;
        background: #075f8e;
        text-align: center;
        z-index: 2000;
        cursor: pointer;
    }
}

.map-renderer-box {
    width: 100%;
    height: 100%;
    position: relative;
}

.map {
    width: 100%;
    height: 100%;
    border-radius: 10px;
}

.box-middle {
    background: rgba(59, 116, 255, 0.15);
    width: 45%;
    margin-left: 10px;
    height: calc(100vh - 120px);
    display: flex;
    flex-direction: column;
}

.tab-section {
    display: flex;
    flex-direction: row;
    height: 100%;
    // align-items: flex-start;
    // margin-bottom: 0px;
}
.tab-box{
    position: relative;
    top: -25px;
    display: flex;                  /* 设置父容器为 flex 布局 */
    justify-content: flex-end;
    gap: 10px;                      /* 子元素之间的间距，可以根据需求调整 */
    .tab {
        padding: 5px 8px;
        width: 75px;
        margin-top: 10px;
        background-color: rgba(6,31,74, 0.5);
        border-radius: 5px;
        cursor: pointer;
        color: #fff;
        font-weight: bold;
        margin-right: 10px;
        border: 1px solid rgb(9, 66, 165);
        height: 30px;
        line-height: 20px;
        font-size: 14px;
        white-space: nowrap;
        overflow-wrap: break-word;
    }
}
.tab {
    padding: 5px 8px;
    margin-top: 10px;
    background-color: rgba(6,31,74, 0.5);
    border-radius: 5px;
    cursor: pointer;
    color: #fff;
    font-weight: bold;
    margin-right: 10px;
    border: 1px solid rgb(9, 66, 165);
    height: 30px;
    line-height: 20px;
    font-size: 14px;
    white-space: nowrap;
    overflow-wrap: break-word;
}

.tab.active {
    background-image: linear-gradient(180deg,
            rgba(70, 145, 217, 1) 0,
            rgba(21, 81, 181, 1) 100%);
    border: 1px solid #719fff;
}

.video-section2 {
    height: 800px;
    width: 100%;
}

.video-player {
    width: 100%;
    height: 100%;
    object-fit: cover;
}

.task-name {
    margin: 0 10px 10px 10px;
    height: 140px;
    width: calc(100% - 20px);
    display: flex;
    align-items: center;
    gap: 8px;
    border: 1px solid #0056b3;
}

.task-meta {
    min-width: 0;
    flex: 1 1 0;
    margin: 15px 8px;
    display: flex;
    flex-direction: column;
    gap: 6px;
    overflow: hidden;
}

.task-meta span:last-child {
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
}

.task-route-meta { flex: 1.35 1 0; }
.task-route-value { min-width: 0; display: flex; align-items: center; gap: 10px; }
.task-route-value > span { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
.task-action {
    flex: 0 0 auto;
    min-width: 104px;
    height: 36px;
    padding: 0 10px;
    border: 1px solid #719fff;
    border-radius: 4px;
    background: rgba(59, 116, 255, 0.15);
    box-shadow: inset 0 0 15px 1px rgba(34, 135, 255, 0.5);
    color: #fff;
    font-size: 14px;
    cursor: pointer;
}
.task-action:hover:not(:disabled) { background: skyblue; }
.task-action:disabled { cursor: not-allowed; opacity: .65; }

.task-name h3 {
    font-size: 18px;
    font-weight: bold;
    color: #fff;
}

.box-right {
    width: 25%;
    background: rgba(59, 116, 255, 0.15);
    margin-left: 10px;
    padding: 10px 0;
    height: calc(100vh - 120px);
    display: flex;
    flex-direction: column;
}

.tab-section {
    display: flex;
    flex-direction: row;
    align-items: flex-start;
    margin-bottom: 10px;
}

.upper-part {
    height: fit-content;
    margin-bottom: 10px;
    background-color: rgba(0, 0, 0, 0.15);
    /* 背景色为半透明黑色 */
    // padding: 15px;
    /* 设置内边距，使内容与边框之间有一定间距 */
    // border-radius: 10px;
    /* 设置圆角 */
    margin-bottom: 15px;
    /* 每个信息项之间的间距 */

}

.lower-part {
    height: 45%;
    margin-bottom: 5%;
    background-color: rgba(0, 0, 0, 0.15);
    /* 背景色为半透明黑色 */
    padding: 15px;
    /* 设置内边距，使内容与边框之间有一定间距 */
    // border-radius: 10px;
    /* 设置圆角 */
    // margin-bottom: 15px;
    /* 每个信息项之间的间距 */
}

.section-title {
    font-size: 18px;
    font-weight: bold;
    color: #fff;
    margin-bottom: 10px;
}

.content {
    background: rgba(255, 255, 255, 0.1);
    padding: 10px;
    border-radius: 8px;
    height: 40vh;
}

.row {
    display: flex;
    justify-content: space-between;
    height: 100%;
}

.column {
    width: 30%;
    display: flex;
    flex-direction: column;
    justify-content: flex-start;
}

.image {
    width: 100%;
    height: auto;
    border-radius: 8px;
}

.image-caption {
    text-align: center;
    color: #fff;
    font-weight: bold;
    margin-top: 10px;
}

.info-item {
    margin-bottom: 2px;
}

.info-item p {
    color: #719fff;
    font-weight: bold;
    margin-bottom: 2px;
    margin-left: 8px;
}

.data {
    font-size: 14px;
    color: #ffff !important;
    font-weight: normal;
    margin-top: 2px;
}

/* 每个信息项的外框样式 */
.info-item {
    background-color: rgba(1, 36, 98, 1);
    /* 背景色为半透明黑色 */
    padding: 15px;
    /* 设置内边距，使内容与边框之间有一定间距 */
    // border-radius: 10px;
    /* 设置圆角 */
    margin-bottom: 15px;
    /* 每个信息项之间的间距 */
    display: flex;
    /* 启用 flexbox */
    flex-direction: column;
    /* 垂直排列内容 */
    justify-content: center;
    /* 垂直居中内容 */
    align-items: center;
    /* 水平居中内容 */
    text-align: center;
    /* 确保文字居中 */
}

/* 为每个列中的项目设置适当的间距 */
.column {
    width: 32%;
    /* 每列占据大约1/3的宽度 */
    display: flex;
    flex-direction: column;
}

/* 每个信息项（标题 + 数据）之间的间距 */
.info-item {
    margin-bottom: 2px;
    /* 设置每个信息项之间的间距 */
}

//第二个页面===============================================================================================================
.maintenance-section {
    display: grid;
    grid-template-columns: repeat(2, 1fr);
    /* 设置2列，每列占1份宽度 */
    gap: 20px;
    /* 设置每个矩形框之间的间距 */
}

.info-item2 {
    background-color: rgba(0, 0, 0, 0.15);
    /* 背景色为半透明黑色 */
    padding: 10px;
    // border-radius: 10px;
    margin-bottom: 0px !important;
    text-align: center;
    color: white;
}

.info-item2 p {
    color: #719fff;
    font-weight: bold;
    margin-bottom: 2px;
    margin-left: 8px;
}

/* 标题样式 */
.section-title2 {
    margin-top: 20px;
    font-size: 18px;
    font-weight: bold;
    color: white;
    margin-bottom: 10px;
    /* 给标题和下面的内容间距 */
}

/* 标题样式 */
.section-title {
    margin-top: 20px;
    font-size: 18px;
    font-weight: bold;
    color: white;
    margin-bottom: 2px;
    /* 给标题和下面的内容间距 */
}

/* 控制区域：飞行器夜航灯 */
.parameter-controls {
    display: flex;
    /* 在水平方向上分配空间 */
    align-items: center;
    /* 垂直居中对齐 */
    width: 100%;
    /* 确保宽度填满父容器 */
}

/* 左半部分：飞行器夜航灯和开关 */
.left-side {
    flex: 1;
    /* 左侧部分占据一半的宽度 */
    display: flex;
    // width: 130px;
    color: white;
    justify-content: flex-start;
}

.left-side p {
    margin-right: 2px;
    /* 为标签和开关之间留点间距 */
}

/* 右半部分：限高和输入框 */
.right-side {
    flex: 1;
    /* 右侧部分占据另一半的宽度 */
    display: flex;
    color: white;
    // width: 50px;
    justify-content: flex-start;
    // margin-right: 0px;
}

.right-side p {
    margin-right: 2px;
    /* 为标签和输入框之间留点间距 */
}

/* 每个参数项 */
.parameter-item {
    display: flex;
    align-items: center;
    /* 垂直居中对齐 */
    justify-content: flex-start;
    /* 水平左对齐 */
    padding: 5px;
    /* 给每个元素一点内边距 */
}

.parameter-item2 {
    display: flex;
    align-items: center;

    /* 垂直居中对齐 */
    justify-content: flex-start;
    /* 水平左对齐 */
    padding: 5px;
    /* 给每个元素一点内边距 */
    // margin-left: 20px;
}

/* 控件文本的样式 */
.parameter-item2 p {
    margin-bottom: 0px;

}

/* 开关样式 */
.switch {
    position: relative;
    display: inline-block;
    width: 34px;
    height: 20px;
    margin-left: 5px;
}

.switch input {
    opacity: 0;
    width: 0;
    height: 0;
}

.slider {
    position: absolute;
    cursor: pointer;
    top: 0;
    left: 0;
    right: 0;
    bottom: 0;
    background-color: #ccc;
    transition: 0.4s;
    border-radius: 50px;
}

.slider:before {
    position: absolute;
    content: "";
    height: 12px;
    width: 12px;
    border-radius: 50%;
    left: 4px;
    bottom: 4px;
    background-color: white;
    transition: 0.4s;
}

input:checked+.slider {
    background-color: #2061d5;
    /* 开关启用时背景颜色 */
}

input:checked+.slider:before {
    transform: translateX(14px);
    /* 开关启用时滑块移动 */
}

/* 输入框样式 */
.input-box {
    padding: 5px 10px;
    margin-left: 2px;
    /* 给输入框和文本之间加点间距 */
    border: 1px solid #012b78;
    border-radius: 5px;
    background-color: rgba(0, 0, 0, 0.15);
    color: rgb(255, 255, 255);
    // width: 100px;
    width: 150px;
    /* 设置输入框的宽度 */
    text-align: center;
    box-sizing: border-box;
    /* 包括内边距在内的总宽度 */
}

/* 容器使用 Flexbox 布局，使标题和开关按钮处于同一行 */
.remote-debugging-header {
    display: flex;
    justify-content: space-between;
    /* 左右分配空间 */
    align-items: center;
    /* 垂直居中对齐 */
}

//远程调试部分============================================================================
.last-box {
    padding: 20px 15px;
    height: fit-content;
    width: 100%;
    display: flex;
    justify-content: space-between;
    /* 将子元素分布在两侧 */
    align-items: center;
    /* 垂直居中对齐 */
    // border-bottom: 1px solid rgba(0, 112, 209, 0.566);
}

.item-title {
    color: azure;
    font-size: 18px;
}

.title-box {
    margin-left: 10px;
    background-color: rgba(0, 64, 147, 1);
    color: #ffffff;
    // border: 1px solid #D2CBC3;
    padding: 10px;
    font-size: 16px;
}

.title-box:hover {
    background-color: #0056b3;
}

.item-describe {
    color: #8CB0D3;
    font-size: 16px;
}

.info-item3 {
    background-color: rgba(0, 0, 0, 0.15);
    padding: 10px;
    // border-radius: 10px;
    margin-bottom: 0px !important;
    // text-align: center;
    // color: white;
}

//===============================================================================================================
.operation {
    height: 100%;
}

.info-list {
    list-style-type: none;
    padding: 0;
    color: #fff;
}

.info-list li {
    margin: 5px 0;
    font-weight: bold;
}

.operation {
    height: 100%;
}
</style>
