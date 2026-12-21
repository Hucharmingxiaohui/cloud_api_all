<template>
  <div class="container">
    <!-- <div class="header1">任务管理</div> -->
    <div ref="queryBar" class="operation">
      <el-form :inline="true" :model="queryForm" label-position="right" class="task-query-form">
        <el-form-item label="任务名称" class="query-item query-item-name">
          <el-input
            v-model="queryForm.name"
            placeholder="请输入任务名称"
            class="custom-input"
          ></el-input>
        </el-form-item>
        <el-form-item label="机场" class="query-item query-item-select">
          <el-select v-model="queryForm.dockSn" placeholder="请选择机场" filterable clearable :loading="dockOptionsLoading" :teleported="false" class="select-operation">
            <el-option v-for="dock in dockOptions" :key="dock.device_sn" :value="dock.device_sn" :label="dock.nickname || dock.device_sn" />
          </el-select>
        </el-form-item>
        <el-form-item label="航线名称" class="query-item query-item-name">
          <el-input v-model="queryForm.waylineName" placeholder="请输入航线名称" class="custom-input" clearable />
        </el-form-item>
        <el-form-item label="计划名称" class="query-item query-item-name">
          <el-input v-model="queryForm.planName" placeholder="请输入计划名称" class="custom-input" clearable />
        </el-form-item>
        <el-form-item label="执行方式:" class="query-item query-item-select">
          <el-select
            v-model="queryForm.taskType"
            placeholder="请选择执行方式"
            :teleported="false"
            class="select-operation"
          >
            <el-option value="0" label="立即执行"></el-option>
            <el-option value="1" label="定时执行"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="计划类型:" class="query-item query-item-select">
          <el-select
            v-model="queryForm.planType"
            placeholder="请选择计划类型"
            :teleported="false"
            class="select-operation"
          >
            <el-option value="0" label="点位航线计划"></el-option>
            <el-option value="3" label="普通航线计划"></el-option>
            <el-option value="4" label="光伏板计划"></el-option>
            <el-option value="1" label="风机计划"></el-option>
            <el-option value="2" label="兴趣点环绕计划"></el-option>
            <el-option :value="String(CONSTRUCTION_PLAN_TYPE)" label="工地巡检计划"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item label="任务时间:" class="query-item query-item-time">
          <el-date-picker
            v-model="queryForm.startTime"
            type="datetime"
            placeholder="开始时间"
            value-format="YYYY-MM-DD HH:mm:ss"
            :teleported="false"
            class="task-time-picker"
          />
          <span class="time-range-separator">至</span>
          <el-date-picker
            v-model="queryForm.endTime"
            type="datetime"
            placeholder="结束时间"
            value-format="YYYY-MM-DD HH:mm:ss"
            :teleported="false"
            class="task-time-picker"
          />
        </el-form-item>
        <el-form-item label="任务模式:" class="query-item query-item-select">
          <el-select
            v-model="queryForm.taskMode"
            placeholder="请选择任务模式"
            :teleported="false"
            class="select-operation"
          >
            <el-option value="0" label="普通模式"></el-option>
            <el-option value="1" label="蛙跳模式"></el-option>
          </el-select>
        </el-form-item>
        <el-form-item class="query-actions">
          <!-- 查询按钮 -->
          <el-button
            class="new_btn"
            type="primary"
            :icon="Search"
            @click="refreshTasks"
            >查询
          </el-button>
          <!-- 重置按钮 -->
          <el-button
            class="new_btn1"
            type="primary"
            :icon="Refresh"
            @click="reset"
            >重置
          </el-button>
          <el-button
            class="new_btn1 delete-bg"
            type="primary"
            :icon="Delete"
            @click="batchDeleteTask"
            >删除
          </el-button>
        </el-form-item>
      </el-form>
    </div>
    <div ref="taskContent" class="content">
      <div v-if="CURRENT_CONFIG.constructionOnly === true" ref="transferBar" class="transfer-bar">
        <el-button class="construction-transfer-button" :class="{ 'is-expanded': showTransfers }" :aria-expanded="showTransfers" aria-controls="construction-transfers" @click="showTransfers = !showTransfers">
          <el-icon class="transfer-icon"><Download /></el-icon>
          <span>离线接收工地巡检结果</span>
          <el-icon class="transfer-chevron"><ArrowDown /></el-icon>
        </el-button>
        <div v-show="showTransfers" id="construction-transfers">
          <ConstructionTransfers ref="transfers" />
        </div>
      </div>
      <div ref="tableContainer" class="table-container">
        <el-table
          class="task-table"
          :max-height="tableMaxHeight"
          :data="plansData.data"
          stripe
          @selection-change="handleSelectionChange"
          :row-key="row => row.job_id"
          :header-cell-style="{ height: '43px', color: 'rgba(255, 255, 255, 1)',fontSize: '16px', fontWeight: 'bold', backgroundColor: '#00399A',  borderLeft: '2px #01123288 solid', borderBottom: '1px #154480 solid' }"
        >
          <el-table-column
            type="selection"
            width="55"
            :selectable="isRowSelectable"
          />
          <el-table-column label="序号" align="center" width="60">
            <template #default="scope">
              {{ scope.$index +(paginationProp.current - 1) * paginationProp.pageSize+ 1 }}
            </template>
          </el-table-column>

          <el-table-column label="任务时间" width="300px;">
            <template #default="scope">
              <div
                class="flex-row"
                style="white-space: pre-wrap; justify-content: center;"
              >
                <!-- <div>
                    <div>{{ formatTaskTime(scope.row.begin_time) }}</div>
                    <div>{{ formatTaskTime(scope.row.end_time) }}</div>
                  </div> -->
                <div class="ml10">
                  <div>{{ formatTaskTime(scope.row.execute_time) }}</div>
                  <div>{{ formatTaskTime(scope.row.completed_time) }}</div>
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="状态">
            <template #default="scope">
              <div>
                <div class="flex-display " style="justify-content: center;">
                  <span
                    class="circle-icon"
                    :style="{ backgroundColor: formatTaskStatus(scope.row).color }"
                  ></span>
                  {{ taskStatusLabels[formatTaskStatus(scope.row).text] }}
                  <a-tooltip
                    v-if="!!scope.row.code"
                    placement="bottom"
                    arrow-point-at-center
                  >
                    <template #title>
                      <div>{{ getCodeMessage(scope.row.code) }}</div>
                    </template>
                    <exclamation-circle-outlined
                      class="ml5"
                      :style="{ color: commonColor.WARN, fontSize: '16px' }"
                    />
                  </a-tooltip>
                </div>
                <div v-if="scope.row.status === TaskStatus.Carrying">
                  <a-progress :percent="scope.row.progress || 0" />
                </div>
              </div>
            </template>
          </el-table-column>
          <el-table-column label="任务名称" show-overflow-tooltip="true">
            <template #default="scope">
              <div class="ellipsis">{{ scope.row.job_name }}</div>
            </template>
          </el-table-column>
          <el-table-column label="执行方式">
            <template #default="scope">
              <div>{{ taskTypeLabels[scope.row.task_type] }}</div>
            </template>
          </el-table-column>
          <el-table-column label="任务模式">
            <template #default="scope">
              <div>{{ scope.row.frog_jump_mode ? '蛙跳模式' : '普通模式' }}</div>
            </template>
          </el-table-column>
          <el-table-column label="航线名称" show-overflow-tooltip="true">
            <template #default="scope">
              <div class="ellipsis">
                <span
                  v-if="scope.row.plan_step_seq"
                  style="color: rgba(65, 176, 255, 1); margin-right: 6px;"
                >[{{ scope.row.plan_step_seq }}/{{ scope.row.plan_step_total }}]</span>
                {{ scope.row.file_name }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="机场名称" show-overflow-tooltip="true">
            <template #default="scope">
              <div>{{ scope.row.dock_name }}</div>
            </template>
          </el-table-column>
          <el-table-column label="RTH相对于机场的高度(m)">
            <template #default="scope">
              <div>{{ scope.row.rth_altitude }}</div>
            </template>
          </el-table-column>
          <el-table-column label="失联动作" show-overflow-tooltip="true">
            <template #default="scope">
              <div>{{ outControlAcion[scope.row.out_of_control_action]  }}</div>
            </template>
          </el-table-column>
          <el-table-column label="媒体文件上传" width="200">
            <template #default="scope">
              <div>
                <div class="flex-display flex-align-center">
                  <span
                    class="circle-icon"
                    :style="{ backgroundColor: formatMediaTaskStatus(scope.row).color }"
                  ></span>
                  {{ formatMediaTaskStatus(scope.row).text }}
                  {{ formatMediaTaskStatus(scope.row).number }}
                  <!-- 普通航线的分析状态已不在此展示；其它任务类型保持原样 -->
                  <span
                    v-if="showsAnalysisStatus(scope.row) && showAnalysisStatus(scope.row.job_id)"
                    class="analysis-status"
                    :style="{ color: getAnalysisStatusColor(scope.row.job_id), marginLeft: '8px' }"
                  >
                    {{ getAnalysisStatusText(scope.row.job_id) }}
                  </span>
                </div>
                <div class="pl15">
                  <a-tooltip
                    v-if="formatMediaTaskStatus(scope.row).status === MediaStatus.ToUpload"
                    placement="bottom"
                    arrow-point-at-center
                  >
                    <template #title>
                      <div>立即上传</div>
                    </template>
                    <UploadOutlined
                      class="ml5"
                      :style="{ color: commonColor.BLUE, fontSize: '16px' }"
                      @click="onUploadMediaFileNow(scope.row.job_id)"
                    />
                  </a-tooltip>
                </div>
                <span v-if="isConstructionTask(scope.row)" style="margin-left: 8px; color: #8fcaff">工地巡检 · 手动分析（结果页查看）</span>
                <!-- 显示分析状态 -->
              </div>
            </template>
          </el-table-column>
          <el-table-column label="操作" width="150" fixed="right">
            <template #default="scope">
              <el-popconfirm
                v-if="scope.row.status === TaskStatus.Wait "
                width="220"
                confirm-button-text="确定"
                cancel-button-text="取消"
                icon-color="#626AEF"
                title="你确定要取消飞行任务吗？"
                @confirm="onDeleteTask(scope.row.job_id)"
              >
                <template #reference>
                  <el-button size="small" link type="primary" class="preview"
                    >取消</el-button
                  >
                </template>
              </el-popconfirm>
              <el-popconfirm
                v-if="scope.row.status === TaskStatus.Success || scope.row.status === TaskStatus.Fail || scope.row.status === TaskStatus.CanCel || scope.row.status === TaskStatus.Interrupted || scope.row.status === TaskStatus.Carrying"
                width="220"
                confirm-button-text="确定"
                cancel-button-text="取消"
                icon-color="#626AEF"
                :title="scope.row.status === TaskStatus.Carrying ? '任务仍在执行中，确定删除吗' : '你确定要删除飞行任务吗？请确保飞行器未起飞。'"
                @confirm="onDeleteOtherTask(scope.row.job_id, scope.row.status)"
              >
                <template #reference>
                  <el-button size="small" link type="primary" class="preview"
                    >删除</el-button
                  >
                </template>
              </el-popconfirm>
              <el-button
                size="small"
                link
                type="primary"
                class="preview"
                @click="toTaskResult(scope.row)"
                >任务结果</el-button
              >
              <el-button
                v-if="scope.row.plan_run_id"
                size="small"
                link
                type="primary"
                class="preview"
                :loading="reportGenerating.has(scope.row.plan_run_id)"
                @click="onGeneratePlanRunReport(scope.row.plan_run_id)"
                >生成完整报告</el-button
              >
              <el-button
                v-if="scope.row.plan_run_id"
                size="small"
                link
                type="success"
                class="preview"
                @click="onDownloadPlanRunReport(scope.row.plan_run_id)"
                >下载完整报告</el-button
              >
              <el-popconfirm
                v-if="scope.row.plan_id && scope.row.plan_held"
                width="240"
                confirm-button-text="确定"
                cancel-button-text="取消"
                icon-color="#626AEF"
                title="恢复后将从当前进度继续执行剩余航线，确定恢复吗？"
                @confirm="onResumeMultiWayline(scope.row)"
              >
                <template #reference>
                  <el-button size="small" link type="success" class="preview"
                    >恢复任务</el-button
                  >
                </template>
              </el-popconfirm>
              <el-popconfirm
                v-else-if="scope.row.plan_id && [TaskStatus.Wait, TaskStatus.Carrying, TaskStatus.Paused].includes(scope.row.status)"
                width="240"
                confirm-button-text="确定"
                cancel-button-text="取消"
                icon-color="#E6A23C"
                title="终止后后续航线不再执行，若当前仍有航线在执行，将在当前航线完成后结束本次执行。"
                @confirm="onTerminateMultiWayline(scope.row)"
              >
                <template #reference>
                  <el-button size="small" link type="danger" class="preview"
                    >终止任务</el-button
                  >
                </template>
              </el-popconfirm>
              <el-popconfirm
                v-if="scope.row.status === TaskStatus.Carrying"
                width="220"
                confirm-button-text="确定"
                cancel-button-text="取消"
                icon-color="#626AEF"
                title="你确定要暂停航线吗？"
                @confirm="onSuspendTask(scope.row.job_id)"
              >
                <template #reference>
                  <el-button size="small" link type="primary" class="preview"
                    >暂停航线</el-button
                  >
                </template>
              </el-popconfirm>
              <el-popconfirm
                v-if="scope.row.status === TaskStatus.Paused"
                width="220"
                confirm-button-text="确定"
                cancel-button-text="取消"
                icon-color="#626AEF"
                title="你确定要恢复航线吗？"
                @confirm="onResumeTask(scope.row.job_id)"
              >
                <template #reference>
                  <el-button size="small" link type="primary" class="preview"
                    >恢复航线</el-button
                  >
                </template>
              </el-popconfirm>
              <el-popconfirm
                v-if="breakpointJobIds.has(scope.row.job_id)"
                width="240"
                confirm-button-text="确定"
                cancel-button-text="取消"
                icon-color="#626AEF"
                title="检测到该任务存在断点，确定从断点位置继续飞行吗？"
                @confirm="onBreakpointResume(scope.row)"
              >
                <template #reference>
                  <el-button size="small" link type="warning" class="preview"
                    >断点续飞</el-button
                  >
                </template>
              </el-popconfirm>
            </template>
          </el-table-column>
        </el-table>
      </div>
      <div ref="taskPagination" class="pagination-container">
        <!-- 分页 -->
        <el-pagination
          v-model:current-page="paginationProp.current"
          v-model:page-size="paginationProp.pageSize"
          :page-sizes="paginationProp.pageSizeOptions"
          :total="paginationProp.total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
        >
        </el-pagination>
      </div>
    </div>
  </div>
</template>

<script setup lang="ts">
import { message } from 'ant-design-vue'
import { ElButton, ElDialog, ElUpload, ElMessageBox, ElMessage } from 'element-plus'
import { TableState } from 'ant-design-vue/lib/table/interface'
import { onMounted, watch, provide, reactive, ref, nextTick, onUnmounted } from 'vue'
import { IPage } from '/@/api/http/type'
import { deleteTask, updateTaskStatus, UpdateTaskStatus, getWaylineJobs, Task, uploadMediaFileNow, getTaskResult, poweroffCf, batchDeleteTaskApi, deleteOtherTask, getWaylineBreakpoint, breakpointResume, terminateMultiWaylineApi, resumeMultiWaylineApi } from '/@/api/wayline'
import { useMyStore } from '/@/store'
import { ELocalStorageKey, ERouterName, EDeviceTypeName } from '/@/types/enums'
import { useFormatTask } from './use-format-task'
import { TaskStatus, TaskProgressInfo, TaskProgressStatus, TaskProgressWsStatusMap, MediaStatus, MediaStatusProgressInfo, TaskMediaHighestPriorityProgressInfo } from '/@/types/task'
import { useTaskWsEvent } from './use-task-ws-event'
import { getErrorMessage } from '/@/utils/error-code/index'
import { commonColor } from '/@/utils/color'
import { ExclamationCircleOutlined, UploadOutlined } from '@ant-design/icons-vue'
import { useRouter } from 'vue-router'
import { CONSTRUCTION_PLAN_TYPE, isConstructionTask } from '../construction/constructionTaskType'
import ConstructionTransfers from '../construction/ConstructionTransfers.vue'
import { getDeviceTopo, getUnreadDeviceHms, updateDeviceHms, getPlatformInfo, isAnalyzedApi, startTaskAnasisyApi, getAllWorkspaceInfo, getBindingDevices } from '/@/api/manage'
import { Device } from '/@/types/device'
import CustomTree from '/@/components/substationTree.vue'
import { getRoot } from '/@/root'
import { Search, Refresh, Plus, Delete, Download, ArrowDown } from '@element-plus/icons-vue'
import { CURRENT_CONFIG } from '/@/api/http/config'
import { createPlanRunReportApi, downloadPlanRunReportApi, getPlanRunReportStatusApi } from '/@/api/media'
const router = useRouter()
const transfers = ref<InstanceType<typeof ConstructionTransfers>>()
const showTransfers = ref(false)
const queryBar = ref<HTMLElement>()
const taskContent = ref<HTMLElement>()
const transferBar = ref<HTMLElement>()
const tableContainer = ref<HTMLElement>()
const taskPagination = ref<HTMLElement>()
const tableMaxHeight = ref<number>()
let tableResizeObserver: ResizeObserver | undefined
let tableResizeFrame: number | undefined

function updateTableMaxHeight () {
  if (!taskContent.value || !tableContainer.value || !taskPagination.value) return
  const height = Math.max(1, Math.floor(
    taskContent.value.getBoundingClientRect().bottom -
    tableContainer.value.getBoundingClientRect().top -
    taskPagination.value.getBoundingClientRect().height
  ))
  if (tableMaxHeight.value !== height) tableMaxHeight.value = height
}

function scheduleTableResize () {
  if (tableResizeFrame !== undefined) return
  tableResizeFrame = window.requestAnimationFrame(() => {
    tableResizeFrame = undefined
    updateTableMaxHeight()
  })
}

onMounted(() => {
  updateTableMaxHeight()
  tableResizeObserver = new ResizeObserver(scheduleTableResize)
  for (const element of [taskContent.value, queryBar.value, transferBar.value, taskPagination.value]) {
    if (element) tableResizeObserver.observe(element)
  }
  window.addEventListener('resize', scheduleTableResize)
})

onUnmounted(() => {
  tableResizeObserver?.disconnect()
  window.removeEventListener('resize', scheduleTableResize)
  if (tableResizeFrame !== undefined) window.cancelAnimationFrame(tableResizeFrame)
})

function refreshTasks () {
  body.page = 1
  paginationProp.current = 1
  getPlans()
  transfers.value?.refresh()
}

const selectedData = ref([])
// 存储已处理的任务ID，避免重复分析
const analyzedTasks = ref(new Set())
// 存储任务分析状态
const taskAnalysisStatus = ref(new Map()) // Map<job_id, { status: 'analyzing' | 'completed' | 'none', loading: boolean }>()
// 维护正在分析的任务列表
const analyzingTasks = ref(new Set<string>()) // 存储正在分析的任务ID
let analysisTimer: number | null = null // 定时器引用

const queryForm = reactive({
  name: '', // 任务名称
  dockSn: '',
  waylineName: '',
  planName: '',
  taskType: '', // 执行方式：0立即1定时
  planType: '', // 计划类型：0点位航线 1风机 2兴趣点环绕 3普通航线 4光伏
  startTime: '', // 任务开始时间
  endTime: '', // 任务结束时间
  taskMode: '' // 任务模式：0普通模式 1蛙跳模式
})

const taskTypeLabels = {
  0: '立即任务',
  1: '定时任务',
  2: '条件任务'
} as { [key: string]: string }

const taskStatusLabels = {
  'To be performed': '准备中',
  'In progress': '任务执行中',
  'Task completed': '任务已完成',
  'Task canceled': '任务已取消',
  'Task failed': '任务执行失败',
  'Paused ': '任务中止',
  Interrupted: '任务中断'
}

const outControlAcion = {
  0: '返航',
  1: '悬停',
  2: '降落'
} as { [key: string]: string }

function isRowSelectable (row, index) {
  return (
    row.status === TaskStatus.Success ||
    row.status === TaskStatus.Fail ||
    row.status === TaskStatus.CanCel ||
    row.status === TaskStatus.Interrupted
  )
}

const store = useMyStore()
const workspaceId = localStorage.getItem(ELocalStorageKey.WorkspaceId)!
const dockOptions = ref<Device[]>([])
const dockOptionsLoading = ref(false)

async function loadDockOptions () {
  dockOptionsLoading.value = true
  try {
    const options: Device[] = []
    let page = 1
    let total = 0
    do {
      const res = await getBindingDevices(workspaceId, { page, page_size: 100, total: 0 }, EDeviceTypeName.Dock)
      if (res.code !== 0) throw new Error(res.message || '机场列表加载失败')
      options.push(...res.data.list)
      total = res.data.pagination.total
      if (!res.data.list.length) break
      page++
    } while (options.length < total)
    dockOptions.value = Array.from(new Map(options.map(dock => [dock.device_sn, dock])).values())
  } catch (_) {
    ElMessage.error('机场列表加载失败，请刷新重试')
  } finally {
    dockOptionsLoading.value = false
  }
}
const userId = ref(localStorage.getItem(ELocalStorageKey.UserId)!)
const body: IPage = {
  page: 1,
  total: 0,
  page_size: 10
}
const paginationProp = reactive({
  pageSizeOptions: ['10', '20', '40'],
  showQuickJumper: true,
  showSizeChanger: true,
  pageSize: 10,
  current: 1,
  total: 0
})
type Pagination = TableState['pagination']
const customFooter = null
const plansData = reactive({
  data: [] as Task[]
})
const open = ref<boolean>(false)
const { formatTaskType, formatTaskTime, formatLostAction, formatTaskStatus, formatMediaTaskStatus } = useFormatTask()

// 设备任务执行进度更新
function onTaskProgressWs (data: TaskProgressInfo) {
  const { bid, output } = data
  if (output) {
    const { status, progress } = output || {}
    const taskItem = plansData.data.find(task => task.job_id === bid)
    if (!taskItem) return
    if (status) {
      taskItem.status = TaskProgressWsStatusMap[status]
      // 执行中，更新进度
      if (status === TaskProgressStatus.Sent || status === TaskProgressStatus.inProgress) {
        taskItem.progress = progress?.percent || 0
      } else if ([TaskProgressStatus.Rejected, TaskProgressStatus.Canceled, TaskProgressStatus.Timeout, TaskProgressStatus.Failed].includes(status)) {
        getPlans()
      } else if ([TaskProgressStatus.OK].includes(status)) {
        getPlans()
      }
    }
  }
}

// 媒体上传进度更新
function onTaskMediaProgressWs (data: MediaStatusProgressInfo) {
  const { media_count: mediaCount, uploaded_count: uploadedCount, job_id: jobId } = data
  if (isNaN(mediaCount) || isNaN(uploadedCount) || !jobId) {
    return
  }
  const taskItem = plansData.data.find(task => task.job_id === jobId)
  if (!taskItem) return
  if (mediaCount === uploadedCount) {
    taskItem.uploading = false
  } else {
    taskItem.uploading = true
  }
  taskItem.media_count = mediaCount
  if (taskItem.saved_count && taskItem.saved_count > 0) {
    taskItem.uploaded_count = uploadedCount + taskItem.saved_count
  } else {
    taskItem.uploaded_count = uploadedCount
  }
}

function onoTaskMediaHighestPriorityWS (data: TaskMediaHighestPriorityProgressInfo) {
  const { pre_job_id: preJobId, job_id: jobId } = data
  const preTaskItem = plansData.data.find(task => task.job_id === preJobId)
  const taskItem = plansData.data.find(task => task.job_id === jobId)
  if (preTaskItem) {
    preTaskItem.uploading = false
  }
  if (taskItem) {
    taskItem.uploading = true
  }
}
function getCodeMessage (code: number) {
  // 按错误码展示中文错误信息，不再显示错误码
  return getErrorMessage(code)
}

/**
 * @description: 跳转到任务结果页面,传递参数
 * @param {Number} job_id 任务id
 * */
const root = getRoot()
function toTaskResult (val) {
  localStorage.setItem('TaskInfo', JSON.stringify(val))
  localStorage.setItem('TaskResultFromTaskList', '1')
  router.push({ path: '/task/taskResult', query: { job_id: val.job_id } })
}

/**
 * 多航线计划：生成本次执行批次的完整报告，并等待后台生成结果
 */
async function onGeneratePlanRunReport (runId: string) {
  if (!runId) return
  try {
    const response = await createPlanRunReportApi(runId)
    if (response.code !== 0) {
      ElMessage.warning((response as any).message || '报告生成失败')
      return
    }
    reportGenerating.value.add(runId)
    await waitPlanRunReport(runId)
  } catch (error) {
    console.error('生成本次完整报告失败:', error)
    ElMessage.error('生成报告失败，请稍后重试')
  } finally {
    reportGenerating.value.delete(runId)
  }
}

/**
 * 等待后台报告生成结束，最多约 4 分钟
 */
async function waitPlanRunReport (runId: string): Promise<string> {
  for (let i = 0; i < 120; i++) {
    await new Promise(resolve => setTimeout(resolve, 2000))
    try {
      const res = await getPlanRunReportStatusApi(runId)
      const status = (res as any).data?.status || ''
      if (status === 'SUCCESS') {
        ElMessage.success('报告生成成功，可点击下载完整报告')
        return status
      }
      if (status === 'FAILED') {
        ElMessage.error((res as any).data?.message || '报告生成失败')
        return status
      }
    } catch (error) {
      console.error('查询报告生成状态失败:', error)
    }
  }
  ElMessage.warning('报告仍在生成中，请稍后再点击下载完整报告')
  return 'GENERATING'
}

/**
 * 多航线计划：下载完整报告，生成中时提示等待
 */
async function onDownloadPlanRunReport (runId: string) {
  if (!runId) return
  if (reportGenerating.value.has(runId)) {
    ElMessage.warning('报告正在生成中，请稍候再下载')
    return
  }
  try {
    const statusRes = await getPlanRunReportStatusApi(runId)
    const status = (statusRes as any).data?.status || ''
    if (status === 'GENERATING') {
      ElMessage.warning('报告正在生成中，请稍候再下载')
      return
    }
    if (status === 'FAILED') {
      ElMessage.error((statusRes as any).data?.message || '报告生成失败，请重新生成')
      return
    }
    const data = await downloadPlanRunReportApi(runId)
    // 未就绪时后端返回 JSON 业务结果（响应类型为 application/json），而不是 xls 二进制
    if (!data || (data.type && String(data.type).includes('json'))) {
      ElMessage.warning('报告尚未生成完成，请稍候再试')
      return
    }
    const url = window.URL.createObjectURL(new Blob([data]))
    const link = document.createElement('a')
    link.href = url
    link.download = `多航线本次执行报告_${runId}.xls`
    document.body.appendChild(link)
    link.click()
    document.body.removeChild(link)
    window.URL.revokeObjectURL(url)
  } catch (error) {
    console.error('下载本次完整报告失败:', error)
    ElMessage.error('下载报告失败，请稍后重试')
  }
}

/**
 * 获取任务列表
 */
function getPlans () {
  getWaylineJobs(workspaceId, { ...body, ...queryForm }).then(res => {
    if (res.code !== 0) {
      return
    }
    plansData.data = res.data.list
    paginationProp.total = res.data.pagination.total
    paginationProp.current = res.data.pagination.page
    loadBreakpointJobIds(res.data.list)
  })
}

// 存在断点可续飞的任务 id 集合
const breakpointJobIds = ref(new Set<string>())
// 正在等待后台生成完整报告的执行批次，用于按钮 loading 与下载前拦截
const reportGenerating = ref(new Set<string>())

/**
 * 拉取列表内各任务的断点信息，标记可断点续飞的任务
 */
async function loadBreakpointJobIds (rows: any[]) {
  const ids = new Set<string>()
  await Promise.all((rows || []).map(async row => {
    if (!row?.job_id) {
      return
    }
    try {
      const res = await getWaylineBreakpoint(workspaceId, row.job_id)
      if (res.code === 0 && res.data) {
        ids.add(row.job_id)
      }
    } catch (e) {
      // 单个任务断点查询失败不影响列表
    }
  }))
  breakpointJobIds.value = ids
}

/**
 * 断点续飞
 */
async function onBreakpointResume (row: any) {
  const res = await breakpointResume(workspaceId, row.job_id)
  if (res.code !== 0) {
    message.error(res.message || '断点续飞失败')
    return
  }
  message.success('断点续飞任务下发成功')
  breakpointJobIds.value.delete(row.job_id)
  getPlans()
}

/**
 * 终止多航线：停止当前航线，后续航线不再执行
 */
async function onTerminateMultiWayline (row: any) {
  if (!row.plan_id) return
  try {
    const res = await terminateMultiWaylineApi(row.plan_id)
    if (res.code !== 0) {
      message.error(res.message || '终止失败')
      return
    }
    message.success('已终止，后续航线不再执行')
    getPlans()
  } catch (error) {
    console.error('终止多航线失败:', error)
    message.error('终止失败，请稍后重试')
  }
}

/**
 * 恢复多航线：把挂起的航线放回调度链
 */
async function onResumeMultiWayline (row: any) {
  if (!row.plan_id) return
  try {
    const res = await resumeMultiWaylineApi(row.plan_id)
    if (res.code !== 0) {
      message.error(res.message || '恢复失败')
      return
    }
    message.success('已恢复，将按电量继续执行')
    getPlans()
  } catch (error) {
    console.error('恢复多航线失败:', error)
    message.error('恢复失败，请稍后重试')
  }
}

// 重置
function reset () {
  queryForm.name = ''
  queryForm.dockSn = ''
  queryForm.waylineName = ''
  queryForm.planName = ''
  queryForm.taskType = ''
  queryForm.planType = ''
  queryForm.startTime = ''
  queryForm.endTime = ''
  queryForm.taskMode = ''
  body.page = 1
  paginationProp.current = 1
  getPlans()
}
// ----------------------------------------------------------------调用算法进行结果分析-------------------------------------------------------------------

/**
 * 保存任务图片并分析
 */
async function anaysisTaskResult (row) {
  if (isConstructionTask(row)) return
  try {
    const res = await startTaskAnasisyApi({ jobId: row.job_id })

    if (res.data === '603') {
      // 图片部分上传，分析条件不成熟
      taskAnalysisStatus.value.set(row.job_id, { status: 'waiting', loading: true })
    }

    // 开始分析后，将探测任务添加到分析列表
    if (!analyzingTasks.value.has(row.job_id)) {
      analyzingTasks.value.add(row.job_id)
    }
  } catch (error) {
    console.error('开始分析失败:', error)
    // 分析失败，从分析列表中移除
    analyzingTasks.value.delete(row.job_id)
    taskAnalysisStatus.value.set(row.job_id, { status: 'none', loading: false })
  }
}

/**
 * 判断是否已经分析过, 并更新状态  后续这部分要优化，分析状态要写入任务结果表格中
 */
async function checkAnaysisStaus (row) {
  if (isConstructionTask(row)) return
  try {
    const res = await isAnalyzedApi(row.job_id)

    if (res.data === 0) {
      // 未分析过，开始分析
      if (!analyzingTasks.value.has(row.job_id)) {
        analyzingTasks.value.add(row.job_id)
      }
      taskAnalysisStatus.value.set(row.job_id, { status: 'analyzing', loading: true })
      // await anaysisTaskResult(row)
    } else if (res.data === 1) {
      // 已经分析完成
      analyzingTasks.value.delete(row.job_id) // 从分析列表中移除
      taskAnalysisStatus.value.set(row.job_id, { status: 'completed', loading: false })
    } else if (res.data === 4) {
      // 分析条件不成熟，上传的图片不完整
      if (!analyzingTasks.value.has(row.job_id)) {
        analyzingTasks.value.add(row.job_id)
      }
      taskAnalysisStatus.value.set(row.job_id, { status: 'waiting', loading: true })
    } else {
      // 正在分析
      if (!analyzingTasks.value.has(row.job_id)) {
        analyzingTasks.value.add(row.job_id)
      }
      taskAnalysisStatus.value.set(row.job_id, { status: 'analyzing', loading: true })
    }
  } catch (error) {
    console.error('检查分析状态失败:', error)
    // 检查失败，从分析列表中移除
    analyzingTasks.value.delete(row.job_id)
    taskAnalysisStatus.value.set(row.job_id, { status: 'none', loading: false })
  }
}

function startAnalysisTimer () {
  // 清除现有定时器
  if (analysisTimer) {
    clearInterval(analysisTimer)
  }

  // 设置新的定时器，每10秒检查一次
  analysisTimer = setInterval(() => {
    if (analyzingTasks.value.size > 0) {
      console.log(`定时检查分析状态，当前有 ${analyzingTasks.value.size} 个任务正在分析`)

      // 遍历正在分析的任务列表，逐个检查状态
      analyzingTasks.value.forEach(jobId => {
        const task = plansData.data.find(item => item.job_id === jobId)
        if (task) {
          checkSingleTaskAnalysisStatus(task)
        } else {
          // 如果任务不在当前数据中，从分析列表中移除
          analyzingTasks.value.delete(jobId)
        }
      })
    }
  }, 10000) // 10秒检查一次
}

/**
 * 检查单个任务的分析状态
 */
async function checkSingleTaskAnalysisStatus (task) {
  if (isConstructionTask(task) || !showsAnalysisStatus(task)) { analyzingTasks.value.delete(task.job_id); return }
  try {
    const res = await isAnalyzedApi(task.job_id)

    if (res.data === 1) {
      // 分析完成
      analyzingTasks.value.delete(task.job_id)
      taskAnalysisStatus.value.set(task.job_id, { status: 'completed', loading: false })
      console.log(`任务 ${task.job_id} 分析完成`)
    } else if (res.data === 0) {
      // 未分析，可能是分析失败，重新分析
      console.log(`任务 ${task.job_id} 未分析，重新开始分析`)
      taskAnalysisStatus.value.set(task.job_id, { status: 'analyzing', loading: true })
      await anaysisTaskResult(task)
    }
    // 其他状态（分析中）保持不变
  } catch (error) {
    console.error(`检查任务 ${task.job_id} 分析状态失败:`, error)
    // 检查失败，暂时保留在分析列表中，下次继续检查
  }
}

/**
 * 初始化分析状态检查
 */
function initAnalysisStatusCheck () {
  // 启动定时器
  startAnalysisTimer()

  // 初始检查所有已上传媒体文件的任务
  plansData.data.forEach(row => {
    const statusInfo = formatMediaTaskStatus(row)
    if (!isConstructionTask(row) && showsAnalysisStatus(row) && statusInfo.text === '已上传' && !analyzedTasks.value.has(row.job_id)) {
      analyzedTasks.value.add(row.job_id)
      checkAnaysisStaus(row)
    }
  })
}

/**
 * 添加深度监听，当媒体文件状态变为"已上传"时自动分析
 */
watch(
  () => plansData.data,
  (newData, oldData) => {
    // 1. 数据更新后，确保定时器运行
    if (!analysisTimer) {
      initAnalysisStatusCheck()
    }

    // 2. 检查新数据中需要分析的任务
    newData.forEach(row => {
      const statusInfo = formatMediaTaskStatus(row)

      // 当状态为"已上传"且未分析过时，执行分析
      if (!isConstructionTask(row) && showsAnalysisStatus(row) && statusInfo.text === '已上传' && !analyzedTasks.value.has(row.job_id)) {
        analyzedTasks.value.add(row.job_id)

        // 使用nextTick确保DOM更新完成后再执行
        nextTick(() => {
          console.log('上传图片完成，进行分析....')
          checkAnaysisStaus(row)
        })
      }
    })
    // 3. 清理旧数据中不再存在的任务的分析状态
    if (oldData && oldData.length > 0) {
      const newJobIds = new Set(newData.map(item => item.job_id))
      oldData.forEach(oldRow => {
        if (!newJobIds.has(oldRow.job_id)) {
          // 如果任务已从数据中移除，清理相关状态
          analyzingTasks.value.delete(oldRow.job_id)
          analyzedTasks.value.delete(oldRow.job_id)
        }
      })
    }
  },
  {
    deep: true,
    immediate: true
  }
)

// 监听数据变化，重新初始化分析检查
watch(
  () => plansData.data,
  () => {
    // 数据更新后，确保定时器运行
    if (!analysisTimer) {
      initAnalysisStatusCheck()
    }
  },
  { deep: true }
)

/**
 * 获取任务分析状态显示文本
 */
function getAnalysisStatusText (jobId) {
  const statusInfo = taskAnalysisStatus.value.get(jobId)
  if (!statusInfo) return ''

  switch (statusInfo.status) {
    case 'analyzing':
      return '分析中'
    case 'completed':
      return '分析完成'
    case 'waiting':
      return '部分文件上传'
    case 'none':
      return '分析异常'
    default:
      return ''
  }
}

/**
 * 获取任务分析状态颜色
 */
function getAnalysisStatusColor (jobId) {
  const statusInfo = taskAnalysisStatus.value.get(jobId)
  if (!statusInfo) return '#666'

  switch (statusInfo.status) {
    case 'analyzing':
      return commonColor.WARN // 黄色
    case 'completed':
      return commonColor.SUCCESS // 绿色
    default:
      return '#666'
  }
}

/**
 * 是否显示分析状态
 */
function showAnalysisStatus (jobId) {
  const statusInfo = taskAnalysisStatus.value.get(jobId)
  return statusInfo
}

/**
 * 该任务是否参与分析状态展示与检查。
 * 普通航线（plan_type=3）不展示分析，也不自动触发分析；
 * 点位航线、风机、兴趣点、光伏等其它类型保持原有行为。
 */
function showsAnalysisStatus (row: any) {
  return Number(row?.plan_type) !== 3
}

// -------------------------------------------------------------------------------------------------------------------

useTaskWsEvent({
  onTaskProgressWs,
  onTaskMediaProgressWs,
  onoTaskMediaHighestPriorityWS,
})

onMounted(() => {
  getPlans()
  loadDockOptions()
  initAnalysisStatusCheck()
})

// 组件卸载时清除定时器
onUnmounted(() => {
  if (analysisTimer) {
    clearInterval(analysisTimer)
    analysisTimer = null
  }
})

// ============================================================分页数据==========================================================
// 分页事件
function handleSizeChange (val: number) {
  paginationProp.pageSize = val
  paginationProp.current = 1
  refreshData(paginationProp)
}
function handleCurrentChange (val: number) {
  paginationProp.current = val
  refreshData(paginationProp)
}

function refreshData (page: Pagination) {
  body.page = page?.current!
  body.page_size = page?.pageSize!
  getPlans()
}
//= ================================================================================================================================
// 删除准备中的任务
async function onDeleteTask (jobId: string) {
  const { code } = await deleteTask(workspaceId, {
    job_id: jobId
  })
  if (code === 0) {
    ElMessage.success('任务删除成功!')
    getPlans()
  }
  if (code === -1) {
    ElMessage.error('设备不在线!')
  }
}

// 删除失败、成功、取消状态的任务
async function onDeleteOtherTask (jobId: string, status: any) {
  try {
    // 执行状态，先进行挂起操作
    if (status === TaskStatus.Carrying) {
      const { code } = await updateTaskStatus(workspaceId, {
        job_id: jobId,
        status: UpdateTaskStatus.Suspend
      })
    }
    deleteOtherTask(jobId).then(res => {
      if (res.code !== 0) {
        return
      }
      ElMessage.success('任务删除成功!')
      getPlans()
    })
  } catch (error) {

  }
}

// 批量删除失败、成功、取消状态的任务
function handleSelectionChange (val:any) {
  selectedData.value = val
}
async function batchDeleteTask () {
  try {
    if (selectedData.value.length === 0) {
      ElMessage.warning('请选择要删除的数据!')
      return
    }
    const obj = selectedData.value.map(item => item.job_id)
    ElMessageBox.confirm('确定要删除选中的数据吗?', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
      .then(async () => {
        const res = await batchDeleteTaskApi(obj)
        if (res.code !== 0) {
          return
        }
        ElMessage.success('删除成功!')
        await getPlans()
      })
  } catch (e) {

  }
}

// 挂起任务
async function onSuspendTask (jobId: string) {
  const { code } = await updateTaskStatus(workspaceId, {
    job_id: jobId,
    status: UpdateTaskStatus.Suspend
  })
  if (code === 0) {
    ElMessage.success('任务挂起成功!')
    getPlans()
  }
}

// 解除挂起任务
async function onResumeTask (jobId: string) {
  const { code } = await updateTaskStatus(workspaceId, {
    job_id: jobId,
    status: UpdateTaskStatus.Resume
  })
  if (code === 0) {
    ElMessage.success('解除挂起成功!')
    getPlans()
  }
}

// 立即上传媒体
async function onUploadMediaFileNow (jobId: string) {
  const { code } = await uploadMediaFileNow(workspaceId, jobId)
  if (code === 0) {
    ElMessage.success('上传图片成功!')
    getPlans()
  }
}

// 跳转到任务直播
function toTaskVideo (val: any) {
  localStorage.setItem('TaskInfo', JSON.stringify(val))
  router.push({ path: '/task/TaskInfo' })
}
</script>

<style lang="scss" scoped>
.construction-transfer-button.el-button {
  height: 34px;
  max-width: 100%;
  padding: 0 14px;
  border: 1px solid #2879a6;
  border-radius: 6px;
  background: linear-gradient(180deg, #123e62, #0b2a49);
  color: #d8f3ff;
  font-size: 13px;
  font-weight: 500;
  transition: background .18s, border-color .18s;

  &:hover, &.is-expanded {
    background: #15466c;
    border-color: #4bbbea;
    color: #fff;
  }
  &:focus-visible { outline: 2px solid #69d1ff; outline-offset: 3px; }
  .transfer-icon { margin-right: 8px; color: #65d4f5; font-size: 16px; }
  .transfer-chevron { margin-left: 12px; transition: transform .18s; }
  &.is-expanded .transfer-chevron { transform: rotate(180deg); }
}
.container {
  height: 100%;
  width: 100%;
  min-width: 0;
  min-height: 0;
  box-sizing: border-box;
  // padding: 10px;
  display: flex;
  flex-direction: column;
  /* 使子元素垂直排列 */
}
.select-operation {
  width: 150px;

  :deep(.el-select__placeholder) {
    color: rgb(182, 182, 182);
    font-size: 14px;
    font-family: Google Sans-Medium;
    font-weight: 500;
  }

  :deep(.el-select__wrapper) {

    // background: rgba(59, 116, 255, 0.15);
    background-color: #0B2756;
    // box-shadow: inset 0px 0px 2px 2px rgba(34, 135, 255, 0.5);
    // box-shadow: 0px 0px 2px 2px rgba(34, 135, 255, 0.5);
    // border: 1px solid #719fff;
    // border-radius: 4px;
    width: 100%;
    height: 30px;
  }

  /**修改下拉图标颜色 */
  :deep(.el-select__caret) {
    color: #ffffff;
  }

  :deep(.el-select-dropdown) {
    background: #012b78;
    box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
    border: 1px solid #719fff;
  }

  :deep(.el-select-dropdown__item) {
    font-size: 14px;
    font-weight: 500;
    color: #ffffff;
  }

  :deep(.el-select-dropdown__item.is-hovering) {

    background-color: skyblue;
  }
}

.task-time-picker {
  width: 148px;
}

.time-range-separator {
  margin: 0 6px;
  color: #c7dcff;
}
.content {
  margin: 15px 12px 16px 12px;
  flex: 1;
  min-height: 0;
  display: flex;
  flex-direction: column;
  overflow: hidden;
}
.main-box {
  display: flex;
  /* 使用 flexbox 布局 */
  height: calc(100vh - 80px);
  /* 设置容器高度为视口高度 */
}

.box-left {
  background: rgba(59, 116, 255, 0.15);
  // -webkit-box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  // box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  width: 20%;
  /* 左侧占据 20% 的宽度 */
  // background-color: #4CAF50; /* 绿色背景 */
  padding: 20px;
  /* 内边距 */
  color: white;
  /* 字体颜色 */
  // transition: 0.5s;
  border-radius: 15px;
  border: none;
  height: 100%;
}

.table-container {
  flex: 0 1 auto;
  min-height: 0;
  overflow: hidden;
}

.task-table {
  --el-table-bg-color: #011C4B;
}

.transfer-bar {
  flex-shrink: 0;
}

// .box-left:hover {
//   box-shadow: inset 0px 0px 20px 3px rgba(34, 135, 255, 0.7);
// }
.box-right {
  background: rgba(59, 116, 255, 0.15);
  // -webkit-box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  // box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  flex: 1;
  /* 右侧占据剩余空间 */
  width: calc(80% - 10px);
  margin-left: 10px;
  // background-color: #2196F3; /* 蓝色背景 */
  padding: 20px;
  /* 内边距 */
  color: white;
  /* 字体颜色 */
  border-radius: 15px;
  border: none;
  height: 100%;
}

// 头部  标题 面包屑
.header1 {
  width: 100%;
  height: 60px;
  background: #05204B;
  padding: 16px;
  font-size: 20px;
  font-weight: bold;
  text-align: start;
  color: aliceblue;
}

.download,
.preview,
.temeasure,
.waylipot,
.wayliedit {
  // height: 28px;
  // width: 40px;
  margin-left: 7px;
}

// 操作部分
.operation {
  display: flex;
  flex-shrink: 0;
  align-items: flex-start;
  background-color: rgba(1, 36, 98, 1);
  border-radius: 4px;
  min-height: 60px;
  margin: 31px 12px 0 12px;
  padding: 12px 18px 4px 15px;

  .task-query-form {
    display: flex;
    flex-wrap: wrap;
    align-items: center;
    gap: 8px 12px;
    width: 100%;
  }

  :deep(.el-form-item) {
    margin-right: 0;
    margin-bottom: 8px;
  }

  :deep(.el-form-item__label) {
    height: 30px;
    line-height: 30px;
  }

  .query-item-name {
    :deep(.el-input) {
      width: 160px;
    }
  }

  .query-item-select {
    width: 220px;
  }

  .query-item-time {
    width: 398px;

    :deep(.el-form-item__content) {
      display: flex;
      align-items: center;
      flex-wrap: nowrap;
    }
  }

  .query-actions {
    margin-left: 4px;

    :deep(.el-form-item__content) {
      display: flex;
      justify-content: flex-end;
      flex-wrap: nowrap;
      gap: 10px;
    }
  }

  :deep(.el-button + .el-button) {
    margin-left: 0;
  }

  .new_btn {
    background-image: linear-gradient(180deg,
        rgba(70, 145, 217, 1) 0,
        rgba(21, 81, 181, 1) 100%);
    border-radius: 4px;
    height: 30px;

    // margin: 12px 0 0 30px;
    .thumbnail_1 {
      width: 12px;
      height: 12px;
      margin: 5px 0 0 12px;
    }

    .btn_text {
      width: 56px;
      height: 18px;
      overflow-wrap: break-word;
      color: rgba(255, 255, 255, 1);
      font-size: 14px;
      font-family: Google Sans-Medium;
      font-weight: 500;
      text-align: left;
      white-space: nowrap;
      line-height: 14px;
      margin: 9px 20px 0 8px;
    }

  }
  .delete-bg{
        background-image: linear-gradient(180deg,
        rgb(243, 172, 172) 0,
        rgb(213 53 5) 100%) !important;
  }
  .new_btn1 {
    background-image: linear-gradient(180deg,
        rgba(248, 212, 94, 1) 0,
        rgba(227, 157, 6, 1) 100%);
    border-radius: 4px;
    height: 30px;

    // margin: 12px 0 0 30px;
    .thumbnail_1 {
      width: 12px;
      height: 12px;
      margin: 5px 0 0 12px;
    }

    .btn_text {
      width: 30px;
      height: 18px;
      overflow-wrap: break-word;
      color: rgba(255, 255, 255, 1);
      font-size: 14px;
      font-family: Google Sans-Medium;
      font-weight: 500;
      text-align: left;
      white-space: nowrap;
      line-height: 14px;
      margin: 9px 20px 0 8px;
    }

  }

}
.ellipsis {
  white-space: nowrap;
  /* 防止换行 */
  overflow: hidden;
  /* 隐藏超出部分 */
  text-overflow: ellipsis;
  /* 显示省略号 */
}
// 输入框
:deep(.el-input) {
  --el-input-border-color: #1d4292;
}

:deep(.el-input__wrapper) {
  background-color: #0B2756;
}

:deep(.el-select__wrapper) {
  background-color: #0B2756;
  box-shadow: 0 0 0 1px #163474 inset;
  color: aliceblue;
}

.btn {
  border: 2px solid #1299C3;
  background: linear-gradient(to top, #11B4FB, #023956);
  color: rgba(255, 255, 255, 0.762);
}

::v-deep .el-table tr {
  background-color: #011C4B !important;
  /* opacity: 0.6; */
  color: #F1F6FF;
  font-weight: bold;
}

// 表格 无数据内容背景设置
:deep(.el-table__empty-block) {
  background-color: #2264a7;
}

/* // 修改高亮当前行颜色 */
::v-deep .el-table tbody tr:hover>td {
  background: rgba(0, 114, 245, 0.6) !important;
}

/* // 斑马线颜色 */

::v-deep .el-table--striped .el-table__body tr.el-table__row--striped td {
  background: rgba(0, 45, 120, 1);
}
// ::v-deep .el-table td
//  {
//   border: 2px solid #01123288 /* 设置列的边框颜色和粗细 */
// }
::v-deep .el-table td
 {
  border: 2px solid #01123288; /* 设置列的边框颜色和粗细 */
  font-size: 16px;
  font-weight: 500;
}

// 表格样式
::v-deep .el-table{
   .cell {
    text-align: center;
    }
}
// // 表头大小
::v-deep .el-table th {
  height: 50px;
  font-size: 16px !important; /* 如果你需要修改表头字体大小，设置一个不同的大小 */
  color: rgba(255, 255, 255, 1);
  background-color: #00399A;
  border-left: 2px #01123288 solid;
  border-bottom: 2px #01123288 solid !important;
}

//分页数据
/* 修改前后箭头未点击时的背景颜色 */
:deep .el-pagination .btn-prev,
:deep .el-pagination .btn-next {
  background-color: #062254 !important;
  color: #fff;
}

.pagination-container {
  display: flex;
  justify-content: center;
  align-items: center;
  flex-shrink: 0;
  padding-top: 12px;
}

/* 修改未点击时的数字方块背景颜色 */
:deep .el-pagination .el-pager li:not(.active):not(.disabled):hover {
  background-color: #2264a7 !important;
}

/* 未点击时的数字方块背景颜色 */
:deep .el-pagination .el-pager li:not(.active):not(.disabled) {
  background-color: #062254 !important;
  color: #fff;
}

:deep(.el-pagination.is-background .el-pager li:not(.is-disabled).is-active) {
  background-color: #124AAD !important; //修改默认的背景色
  color: #fff;
}

::v-deep el-pager {
  background-color: #0B2756;
}

/* 移除表格行的底部边框 */
::v-deep .el-table__body-wrapper .el-table__row {
  border-bottom: none !important;
  /* 或者： */
  box-shadow: none !important;
}

/* 如果仍然看到白色线条，可能是阴影效果的原因 */
::v-deep .el-table__body-wrapper .el-table__row td {
  border-bottom: none !important;
}
// 表格最后一条白线
:deep .el-table__inner-wrapper::before {
  height: 0;
}
.plan-panel-wrapper {
  width: 100%;
  padding: 16px;

  .plan-table {
    background: #fff;
    margin-top: 10px;
  }

  .action-area {

    &::v-deep {
      .ant-btn {
        margin-right: 10px;
        margin-bottom: 10px;
      }
    }
  }

  .circle-icon {
    display: inline-block;
    width: 12px;
    height: 12px;
    margin-right: 3px;
    border-radius: 50%;
    vertical-align: middle;
    flex-shrink: 0;
  }
}

.header {
  width: 100%;
  height: 60px;
  background: #fff;
  padding: 16px;
  font-size: 20px;
  font-weight: bold;
  text-align: start;
  color: #000;
}

/* 使用 ::v-deep 确保深层选择器应用 */
::v-deep .custom-drawer .ant-drawer-header {
  background-color: black;
  /* 头部背景颜色 */
  color: white;
  /* 头部文字颜色 */
}

//分页数据
/* 修改前后箭头未点击时的背景颜色 */
:deep .el-pagination .btn-prev,
:deep .el-pagination .btn-next {
  background-color: #062254 !important;
  color: #fff;
}

/* 修改未点击时的数字方块背景颜色 */
:deep .el-pagination .el-pager li:not(.active):not(.disabled):hover {
  background-color: #2264a7 !important;
}

/* 未点击时的数字方块背景颜色 */
:deep .el-pagination .el-pager li:not(.active):not(.disabled) {
  background-color: #062254 !important;
  color: #fff;
}

:deep(.el-pagination.is-background .el-pager li:not(.is-disabled).is-active) {
  background-color: #124AAD !important; //修改默认的背景色
  color: #fff;
}

::v-deep el-pager {
  background-color: #0B2756;
}

:deep(.el-form-item__label) {
    color: white;
}

::v-deep .el-input__inner {
    color: white;
}
</style>
