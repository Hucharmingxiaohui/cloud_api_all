<template>
  <div class="container">
    <div class="operation">
      <el-form :inline="true" :model="queryForm" label-position="right">
        <el-form-item label="任务名称:">
          <el-input v-model="queryForm.taskName" placeholder="请输入任务名称" class="custom-input" />
        </el-form-item>
        <el-form-item label="EUA任务ID:">
          <el-input v-model="queryForm.euaTaskId" placeholder="请输入EUA任务ID" class="custom-input" />
        </el-form-item>
        <el-form-item>
          <el-button class="new_btn" type="primary" :icon="Search" @click="searchRecords">查询</el-button>
          <el-button class="new_btn1" type="primary" :icon="Refresh" @click="reset">重置</el-button>
          <el-button class="batch-delete" type="danger" :disabled="!selectedRecordIds.length || recordBusy || recordLoading" :loading="recordActionLoading" @click="deleteRecords">批量删除（{{ selectedRecordIds.length }}）</el-button>
        </el-form-item>
      </el-form>
    </div>

    <div class="content">
      <el-table ref="recordTableRef" :data="taskRecordData" v-loading="recordLoading" border style="width: 100%" @selection-change="selectRecords">
        <el-table-column type="selection" width="48" />
        <el-table-column type="index" label="序号" width="70" align="center" />
        <el-table-column prop="taskName" label="任务名称" min-width="230" show-overflow-tooltip />
        <el-table-column prop="planName" label="所属计划名称" min-width="160" show-overflow-tooltip />
        <el-table-column label="任务来源" width="100" align="center">
          <template #default="scope">{{ scope.row.taskSource === 'PATROL' ? '上级巡视' : '平台计划' }}</template>
        </el-table-column>
        <el-table-column prop="euaTaskId" label="EUA任务ID" width="180" show-overflow-tooltip />
        <el-table-column label="下发状态" width="100" align="center">
          <template #default="scope">
            <el-tag v-if="scope.row.success === 1" type="success">成功</el-tag>
            <el-tag v-else-if="scope.row.success === 0" type="danger">失败</el-tag>
            <span v-else>-</span>
          </template>
        </el-table-column>
        <el-table-column label="任务执行状态" width="150" align="center">
          <template #default="scope">
            <el-tag v-if="executionStatus(scope.row) === '已完成'" type="success">已完成</el-tag>
            <el-tag v-else-if="executionStatus(scope.row) === '失败'" type="danger">失败</el-tag>
            <span v-else>{{ executionStatus(scope.row) }}</span>
          </template>
        </el-table-column>
        <el-table-column prop="createTime" label="创建时间" width="180" show-overflow-tooltip />
        <el-table-column label="操作" width="340" fixed="right" align="center">
          <template #default="scope">
            <el-button link type="primary" @click="openTaskResult(scope.row)">任务结果</el-button>
            <el-button link type="primary" :loading="syncLoading[scope.row.id]" :disabled="recordBusy || recordLoading" @click="syncResults(scope.row)">结果同步</el-button>
            <el-button v-if="scope.row.taskSource === 'PATROL'" link type="primary" :loading="reportSyncLoading[scope.row.id]" :disabled="recordBusy || recordLoading" @click="syncResultsAndReport(scope.row)">结果同步上报</el-button>
            <el-button link type="danger" :loading="deleteLoading[scope.row.id]" :disabled="recordBusy || recordLoading" @click="deleteRecord(scope.row)">删除</el-button>
          </template>
        </el-table-column>
      </el-table>
    </div>

    <div class="pagination-wrapper">
      <el-pagination
        v-model:current-page="recordPagination.current"
        v-model:page-size="recordPagination.pageSize"
        :page-sizes="[10, 20, 50, 100]"
        layout="total, sizes, prev, pager, next, jumper"
        :total="recordPagination.total"
        @size-change="getTaskRecords"
        @current-change="getTaskRecords"
      />
    </div>

  </div>
</template>

<script setup lang="ts">
import { computed, onBeforeUnmount, onMounted, reactive, ref } from 'vue'
import { useRouter } from 'vue-router'
import { Refresh, Search } from '@element-plus/icons-vue'
import { ElMessage, ElMessageBox } from 'element-plus'
import { deleteEuaTaskRecord, deleteEuaTaskRecordsBatch, getEuaTaskExecutionStatus, getEuaTaskRecordPage, syncEuaTaskResults, syncEuaTaskResultsAndReport } from '/@/api/cq-eua-plan'
import { createTaskStatusLoader } from './euaTaskStatus'
import { actionError, batchDeleteSucceeded } from './euaActions'

const recordLoading = ref(false)
const router = useRouter()
const taskRecordData = ref<any[]>([])
const executionStatuses = ref<Record<string, string>>({})
const statusLoader = createTaskStatusLoader(getEuaTaskExecutionStatus)
const syncLoading = reactive<Record<string, boolean>>({})
const reportSyncLoading = reactive<Record<string, boolean>>({})
const deleteLoading = reactive<Record<string, boolean>>({})
const recordActionLoading = ref(false)
const selectedRecordIds = ref<Array<number | string>>([])
const recordTableRef = ref<{ clearSelection:() => void }>()
const recordBusy = computed(() => recordActionLoading.value || Object.values(syncLoading).some(Boolean) || Object.values(reportSyncLoading).some(Boolean) || Object.values(deleteLoading).some(Boolean))

function selectRecords (rows: any[]) {
  selectedRecordIds.value = recordLoading.value ? [] : rows.map(row => row.id)
}

async function deleteRecord (row: any) {
  if (!row.id || recordBusy.value || recordLoading.value) return
  deleteLoading[row.id] = true
  try {
    try {
      await ElMessageBox.confirm('是否确定删除？', '提示', { type: 'warning', confirmButtonText: '确定', cancelButtonText: '取消' })
    } catch { return }
    console.info('EUA任务：删除执行记录', row.id)
    const res = await deleteEuaTaskRecord(row.id)
    if (res.code !== 0) {
      ElMessage.error('删除失败')
      await getTaskRecords()
      return
    }
    ElMessage.success('删除成功')
    await getTaskRecords()
  } catch (error: any) {
    ElMessage.error('删除失败')
    await getTaskRecords()
  } finally { deleteLoading[row.id] = false }
}

function executionStatus (row: any) {
  if ((row.success !== 1 && row.success !== '1') || !row.euaTaskId?.trim()) return '—'
  return executionStatuses.value[row.euaTaskId] || '加载中'
}

const queryForm = reactive({
  taskName: '',
  euaTaskId: ''
})

const recordPagination = reactive({
  current: 1,
  pageSize: 10,
  total: 0
})

async function getTaskRecords () {
  selectedRecordIds.value = []
  recordTableRef.value?.clearSelection()
  const token = statusLoader.begin()
  executionStatuses.value = {}
  recordLoading.value = true
  try {
    const res = await getEuaTaskRecordPage({
      page: recordPagination.current,
      pageSize: recordPagination.pageSize,
      taskName: queryForm.taskName,
      euaTaskId: queryForm.euaTaskId
    })
    if (!statusLoader.isCurrent(token)) return
    if (res.code === 0) {
      const data = res.data || {}
      taskRecordData.value = (data.records || []).map(normalizeTaskRecordRow)
      recordPagination.total = data.total || 0
      const lastPage = Math.max(1, Math.ceil(recordPagination.total / recordPagination.pageSize))
      if (recordPagination.current > lastPage) { recordPagination.current = lastPage; await getTaskRecords(); return }
      statusLoader.load(token, taskRecordData.value, (id, text) => {
        executionStatuses.value[id] = text
      })
    } else ElMessage.error(actionError(res, '任务记录加载失败'))
  } catch (error) {
    if (statusLoader.isCurrent(token)) ElMessage.error(actionError(error, '任务记录加载失败'))
  } finally {
    if (statusLoader.isCurrent(token)) recordLoading.value = false
  }
}

function searchRecords () {
  recordPagination.current = 1
  getTaskRecords()
}

function reset () {
  queryForm.taskName = ''
  queryForm.euaTaskId = ''
  recordPagination.current = 1
  getTaskRecords()
}

function openTaskResult (row: any) {
  const businessId = row.businessId || row.business_id || row.taskCode || row.task_code || ''
  const euaTaskId = row.euaTaskId || row.eua_task_id || row.taskId || row.task_id || ''
  router.push({ name: 'euaTaskResult', query: { businessId, euaTaskId, taskName: row.taskName, planName: row.planName } })
}

async function syncResults (row: any) {
  const id = row.id
  if (!id || recordBusy.value || recordLoading.value) return
  syncLoading[id] = true
  try {
    const res = await syncEuaTaskResults(id)
    if (res.code === 0) ElMessage.success(typeof res.data === 'string' ? res.data : actionError(res, '已提交同步'))
    else await ElMessageBox.alert(actionError(res, '结果同步失败'), '结果同步')
  } catch (error: any) {
    await ElMessageBox.alert(actionError(error, '结果同步失败'), '结果同步')
  } finally {
    syncLoading[id] = false
  }
}

function normalizeTaskRecordRow (item: any) {
  return {
    ...item,
    id: item.id,
    taskSource: item.taskSource || item.task_source || '',
    planId: item.planId || item.plan_id,
    businessId: item.businessId || item.business_id || item.taskCode || item.task_code || '',
    taskCode: item.taskCode || item.task_code || item.businessId || item.business_id || '',
    taskName: item.taskName || item.task_name || '',
    planName: item.planName || item.plan_name || '',
    bayId: item.bayId || item.bay_id || '',
    euaTaskId: item.euaTaskId || item.eua_task_id || item.taskId || item.task_id || '',
    taskId: item.taskId || item.task_id || item.euaTaskId || item.eua_task_id || '',
    responseMsg: item.responseMsg || item.response_msg || '',
    success: item.success,
    createTime: item.createTime || item.create_time || '',
    canDelete: item.canDelete !== undefined ? item.canDelete : item.can_delete,
    deleteBlockedReason: item.deleteBlockedReason || item.delete_blocked_reason || ''
  }
}

async function deleteRecords () {
  if (recordBusy.value || recordLoading.value || !selectedRecordIds.value.length) return
  if (selectedRecordIds.value.length > 100) { ElMessage.warning('批量删除最多100条'); return }
  const ids = [...selectedRecordIds.value]
  recordActionLoading.value = true
  try {
    try { await ElMessageBox.confirm('是否确定删除？', '提示', { type: 'warning' }) } catch { return }
    console.info('EUA任务：批量删除选定记录', ids)
    const res = await deleteEuaTaskRecordsBatch(ids)
    if (res.code === 0 && batchDeleteSucceeded(res.data, ids.length)) ElMessage.success('删除成功')
    else ElMessage.error('删除失败')
    await getTaskRecords()
  } catch (error) {
    ElMessage.error('删除失败')
    await getTaskRecords()
  } finally { recordActionLoading.value = false }
}

async function syncResultsAndReport (row: any) {
  const id = row.id
  if (row.taskSource !== 'PATROL' || !id || recordBusy.value || recordLoading.value) return
  reportSyncLoading[id] = true
  try {
    try {
      await ElMessageBox.confirm('将重新同步并向巡视上级上报图片分析结果，是否继续？', '结果同步上报', { type: 'warning', confirmButtonText: '同步上报', cancelButtonText: '取消' })
    } catch {
      return
    }
    const res = await syncEuaTaskResultsAndReport(id)
    if (res.code === 0) ElMessage.success(typeof res.data === 'string' ? res.data : actionError(res, '已提交同步上报'))
    else await ElMessageBox.alert(actionError(res, '结果同步上报失败'), '结果同步上报')
  } catch (error: any) {
    await ElMessageBox.alert(actionError(error, '结果同步上报失败'), '结果同步上报')
  } finally {
    reportSyncLoading[id] = false
  }
}

onMounted(() => {
  getTaskRecords()
})

onBeforeUnmount(() => { statusLoader.begin() })
</script>

<style lang="scss" scoped>
.container {
  width: 100%;
  min-height: calc(100vh - 105px);
  display: flex;
  flex-direction: column;
}
.operation {
  display: flex;
  align-items: center;
  background-color: rgba(1, 36, 98, 1);
  border-radius: 4px;
  height: 60px;
  padding-top: 15px;
  padding-left: 10px;
  margin: 31px 12px 0 12px;

  :deep(.el-form-item__label) {
    color: rgba(255, 255, 255, 0.85);
  }

  .new_btn {
    background-image: linear-gradient(180deg, rgba(70, 145, 217, 1) 0, rgba(21, 81, 181, 1) 100%);
    border-radius: 4px;
    height: 30px;
    border: none;
  }

  .new_btn1 {
    background-image: linear-gradient(180deg, rgba(248, 212, 94, 1) 0, rgba(227, 157, 6, 1) 100%);
    border-radius: 4px;
    height: 30px;
    border: none;
    margin-left: 10px;
  }
}
.custom-input {
  width: 220px;

  :deep(.el-input__wrapper) {
    background-color: #0B2756;
    box-shadow: inset 0 0 0 1px rgba(113, 159, 255, 0.45);
  }

  :deep(.el-input__inner) {
    color: #fff;
  }
}
.content {
  margin: 15px 12px 0 12px;
  flex: 1;
  min-height: 0;
  overflow-y: auto;
}
.pagination-wrapper {
  margin: auto 12px 14px 12px;
  display: flex;
  justify-content: center;
}

:deep(.el-table) {
  background-color: transparent;
  color: rgba(255, 255, 255, 0.86);
}

:deep(.el-table th.el-table__cell) {
  background-color: #0B2756;
  color: #E7F0FF;
  border-color: rgba(113, 159, 255, 0.35);
}

:deep(.el-table tr),
:deep(.el-table td.el-table__cell) {
  background-color: rgba(1, 36, 98, 0.82);
  color: rgba(255, 255, 255, 0.82);
  border-color: rgba(113, 159, 255, 0.25);
}

:deep(.el-table--enable-row-hover .el-table__body tr:hover > td.el-table__cell) {
  background-color: rgba(18, 82, 160, 0.85);
}

:deep(.el-table__empty-block) {
  background-color: rgba(1, 36, 98, 0.82);
}

:deep(.el-table__empty-text) {
  color: rgba(255, 255, 255, 0.6);
}

:deep(.el-pagination) {
  color: rgba(255, 255, 255, 0.75);
}

:deep(.el-pagination .el-pagination__total),
:deep(.el-pagination .el-pagination__jump),
:deep(.el-pagination .el-pagination__goto),
:deep(.el-pagination .el-pagination__classifier) {
  color: rgba(255, 255, 255, 0.72);
}

:deep(.el-pagination .btn-prev),
:deep(.el-pagination .btn-next),
:deep(.el-pagination .el-pager li) {
  background-color: #0B2756;
  color: rgba(255, 255, 255, 0.78);
  border: 1px solid rgba(113, 159, 255, 0.35);
}

:deep(.el-pagination .el-pager li.is-active) {
  background-image: linear-gradient(180deg, rgba(70, 145, 217, 1) 0, rgba(21, 81, 181, 1) 100%);
  color: #fff;
  border-color: rgba(113, 159, 255, 0.65);
}

:deep(.el-pagination .el-input__wrapper),
:deep(.el-pagination .el-select__wrapper) {
  background-color: #0B2756;
  box-shadow: inset 0 0 0 1px rgba(113, 159, 255, 0.35);
}

:deep(.el-pagination .el-input__inner) {
  color: #fff;
}

:deep(.el-dialog) {
  background-color: #06265a;
}

:deep(.el-dialog__title),
:deep(.el-dialog__body),
:deep(.el-dialog__footer) {
  color: rgba(255, 255, 255, 0.86);
}
</style>
