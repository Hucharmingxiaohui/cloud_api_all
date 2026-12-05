<template>
  <div class="container">
    <div class="operation">
      <el-form :inline="true" :model="queryForm" label-position="right">
        <el-form-item label="点位名称:" prop="pointName">
          <el-input
            v-model="queryForm.pointName"
            placeholder="请输入点位名称"
            class="custom-input"
          ></el-input>
        </el-form-item>
        <el-form-item label="点位ID:" prop="id">
          <el-input
            v-model="queryForm.id"
            placeholder="请输入点位ID"
            class="custom-input"
          ></el-input>
        </el-form-item>
        <el-form-item>
          <el-button
            class="new_btn"
            type="primary"
            :icon="Search"
            @click="getPoinntList()"
          >
            查询
          </el-button>
          <el-button
            class="new_btn1"
            type="primary"
            :icon="Refresh"
            @click="handleRest()"
          >
            重置
          </el-button>
          <el-button
            class="new_btn2"
            type="danger"
            :icon="Delete"
            @click="handleDelete()"
          >
            删除
          </el-button>
          <el-button class="new_btn" type="primary" :disabled="pointsLoading || !selectedPointRows.length" @click="showEuaBind(selectedPointRows)">批量绑定航线</el-button>
          <el-upload
            :before-upload="beforeUpload"
            :show-file-list="false"
            :http-request="uploadFile"
            style="display: inline-block;"
            ref="upload"
          >
            <el-button
              class="new_btn"
              type="primary"
              :icon="Upload"
              style="margin:2px 10px 0px 10px"
            >
             导入点位
            </el-button>
          </el-upload>
          <el-button class="new_btn" type="primary" :icon="Upload" @click="prefixImportVisible = true">前缀导入点位</el-button>
          <el-button
            class="new_btn"
            type="primary"
            :icon="Download"
            @click="downloadTemplate()"
          >
            下载模板
          </el-button>
          <el-button
            class="new_btn"
            type="primary"
            :icon="Download"
            :loading="exportingPointData"
            @click="exportPointData()"
          >
            按模板导出
          </el-button>
          <el-button class="new_btn" type="primary" :icon="Download" :loading="exportingEuaData" @click="exportEuaPointData">EUA点位导出</el-button>

        </el-form-item>
      </el-form>
    </div>
    <div class="content point-content">
      <div class="point-tree-panel">
        <div class="point-tree-title">点位表</div>
        <el-tree
          ref="pointTreeRef"
          class="point-tree"
          :data="pointTreeData"
          node-key="id"
          :props="pointTreeProps"
          highlight-current
          default-expand-all
          :expand-on-click-node="false"
          empty-text="暂无点位数据"
          @node-click="handlePointTreeClick"
        >
          <template #default="{ node, data }">
            <span class="tree-node-label" :title="data.label">{{ node.label }}</span>
          </template>
        </el-tree>
      </div>
      <div class="point-main-panel">
      <div class="table-container">
        <el-table ref="pointTableRef" :data="tableData" height="100%" stripe border table-layout="fixed" scrollbar-always-on class="point-table" @selection-change="handleSelectionChange">
          <el-table-column type="selection"  align="center" width="60" min-width="60" resizable></el-table-column>
          <el-table-column
            type="index"
            align="center"
            label="序号"
            width="60" min-width="60" resizable
          />
          <el-table-column label="点位名称" prop="point_name" align="center" width="150" min-width="110" resizable show-overflow-tooltip>
            <template #default="scope">
              <div class="ellipsis">{{ scope.row.point_name }}</div>
            </template>
          </el-table-column>
          <el-table-column label="变电站名称" prop="sub_name" align="center" width="150" min-width="90" resizable show-overflow-tooltip>
          </el-table-column>
          <el-table-column label="区域名称" prop="area_name" align="center" width="140" min-width="80" resizable show-overflow-tooltip>
          </el-table-column>
          <el-table-column label="间隔名称" prop="bay_name" align="center" width="140" min-width="80" resizable show-overflow-tooltip></el-table-column>
          <el-table-column label="主设备名称" prop="device_name" align="center" width="160" min-width="80" resizable show-overflow-tooltip></el-table-column>
          <el-table-column label="部件名称" prop="component_name" align="center" width="140" min-width="80" resizable show-overflow-tooltip></el-table-column>
          <el-table-column label="关联航线名称" align="center" width="180" min-width="110" resizable show-overflow-tooltip>
            <template #default="scope">
              {{ getWaylineName(scope.row.wayline_id) }}
            </template>
          </el-table-column>
          <el-table-column label="关联航线id" prop="wayline_id" align="center" width="180" min-width="120" resizable show-overflow-tooltip></el-table-column>
          <el-table-column label="关联航点号" prop="wayline_point_pos" align="center" width="110" min-width="95" resizable></el-table-column>
          <el-table-column label="图片类型" prop="pic_type" align="center" width="100" min-width="90" resizable>
            <template #default="scope">
              {{ scope.row.pic_type === 0? '可见光':'红外' }}
            </template>
          </el-table-column>
          <el-table-column label="绑定EUA航线名称" prop="eua_route_name" align="center" width="200" min-width="160" resizable show-overflow-tooltip />
          <el-table-column label="操作" align="center" width="260" min-width="260" resizable>
            <template #default="scope">
              <el-button link type="primary" :disabled="pointsLoading" @click="showEuaBind([scope.row])">绑定EUA航线</el-button>
              <el-button
                link
                type="primary"
                @click="showPointEdit(scope.row)"
              >编辑</el-button>
              <el-button
                link
                type="primary"
                :loading="waylineDetailLoading === scope.row.wayline_id"
                @click="showWaylineDetail(scope.row)"
              >航线详情</el-button>
            </template>
          </el-table-column>

          <!-- <el-table-column label="操作" width="150">
            <template #default="scope">
              <el-button link type="danger" @click="handleDelete(scope.row)"
                >删除</el-button
              >
            </template>
          </el-table-column> -->
        </el-table>
      </div>
      </div>
      <div class="pagination-container">
        <!-- 分页 -->
        <el-pagination
          v-model:current-page="paginationProp.pageNo"
          v-model:page-size="paginationProp.pageSize"
          :page-sizes="paginationProp.pageSizeOptions"
          :total="paginationProp.total"
          layout="total, sizes, prev, pager, next, jumper"
          @size-change="handleSizeChange"
          @current-change="handleCurrentChange"
        >
        </el-pagination>
      </div>
      <el-dialog
        v-model="waylineDetailVisible"
        title="航线详情"
        width="520px"
        class="wayline-detail-dialog"
      >
        <div v-if="waylineDetail" class="wayline-detail">
          <div class="detail-header">
            <div class="detail-route-icon">航</div>
            <div>
              <div class="detail-route-name">{{ waylineDetail.name || '未命名航线' }}</div>
              <div class="detail-route-id">ID：{{ waylineDetail.id || '-' }}</div>
            </div>
          </div>
          <div class="detail-grid">
            <div class="detail-card">
              <span class="detail-label">更新时间</span>
              <strong>{{ formatTime(waylineDetail.update_time) }}</strong>
            </div>
            <div class="detail-card">
              <span class="detail-label">创建人</span>
              <strong>{{ waylineDetail.user_name || '-' }}</strong>
            </div>
            <div class="detail-card">
              <span class="detail-label">无人机</span>
              <strong>{{ DEVICE_NAME[waylineDetail.drone_model_key] || waylineDetail.drone_model_key || '-' }}</strong>
            </div>
            <div class="detail-card">
              <span class="detail-label">相机</span>
              <strong>{{ formatPayloadNames(waylineDetail.payload_model_keys) }}</strong>
            </div>
          </div>
        </div>
      </el-dialog>

      <el-dialog v-model="euaBindVisible" title="绑定EUA航线" width="520px" :close-on-click-modal="false" :close-on-press-escape="!euaBinding" :show-close="!euaBinding" :before-close="closeEuaBind">
        <el-form label-width="100px" @submit.prevent="saveEuaBind">
          <el-form-item label="航线名称" required>
            <el-input v-model="euaRouteName" placeholder="请输入EUA航线名称" maxlength="255" show-word-limit :disabled="euaBinding" />
          </el-form-item>
          <div>本次绑定 {{ euaBindIds.length }} 个点位，仅更新名称，不修改已导入的航线ID。</div>
        </el-form>
        <template #footer>
          <el-button :disabled="euaBinding" @click="euaBindVisible = false">取消</el-button>
          <el-button type="primary" :loading="euaBinding" @click="saveEuaBind">确认</el-button>
        </template>
      </el-dialog>

      <el-dialog v-model="prefixImportVisible" title="前缀导入点位" width="520px" :close-on-click-modal="false" :close-on-press-escape="!prefixImporting" :show-close="!prefixImporting" :before-close="closePrefixImport" @closed="resetPrefixImport">
        <el-form label-width="100px" @submit.prevent="submitPrefixImport">
          <el-form-item label="点位名称前缀" required>
            <el-input v-model="pointNamePrefix" placeholder="请输入前缀，例如：航线1" :disabled="prefixImporting" />
          </el-form-item>
          <el-form-item label="Excel文件" required>
            <input ref="prefixFileInput" type="file" accept=".xlsx,.xls" :disabled="prefixImporting" @change="selectPrefixImportFile" />
          </el-form-item>
          <el-alert v-if="prefixImportError" :title="prefixImportError" type="error" :closable="false" show-icon />
        </el-form>
        <template #footer>
          <el-button :disabled="prefixImporting" @click="closePrefixImport(() => { prefixImportVisible = false })">取消</el-button>
          <el-button type="primary" :loading="prefixImporting" :disabled="prefixImporting" @click="submitPrefixImport">导入</el-button>
        </template>
      </el-dialog>

      <!-- 点位编辑弹窗 -->
      <el-dialog
        v-model="pointEditVisible"
        title="编辑点位"
        width="520px"
        :close-on-click-modal="false"
      >
        <el-form :model="pointEditForm" label-width="100px">
          <el-form-item label="区域名称" required>
            <el-input v-model="pointEditForm.areaName" placeholder="请输入区域名称" maxlength="64" />
          </el-form-item>
          <el-form-item label="间隔名称" required>
            <el-input v-model="pointEditForm.bayName" placeholder="请输入间隔名称" maxlength="64" />
          </el-form-item>
          <el-form-item label="主设备名称" required>
            <el-input v-model="pointEditForm.deviceName" placeholder="请输入主设备名称" maxlength="64" />
          </el-form-item>
          <el-form-item label="部件名称" required>
            <el-input v-model="pointEditForm.componentName" placeholder="请输入部件名称" maxlength="64" />
          </el-form-item>
          <el-form-item label="绑定航线">
            <div style="display: flex; gap: 6px; margin-bottom: 6px; width: 100%;">
              <el-input
                v-model="waylineSearchInput"
                placeholder="按名称筛选航线"
                clearable
                @keyup.enter="applyWaylineSearch"
              />
              <el-button type="primary" :icon="Search" @click="applyWaylineSearch">查询</el-button>
            </div>
            <el-select
              v-model="pointEditForm.waylineId"
              placeholder="请选择航线"
              clearable
              filterable
              :loading="waylineOptionsLoading"
              style="width: 100%;"
            >
              <el-option
                v-for="wayline in filteredWaylineOptions"
                :key="wayline.id"
                :label="wayline.name || wayline.id"
                :value="wayline.id"
              />
            </el-select>
          </el-form-item>
          <el-form-item label="关联航点号">
            <el-input v-model="pointEditForm.waylinePointPos" placeholder="请输入关联航点号" maxlength="32" />
          </el-form-item>
          <el-form-item label="图片类型">
            <el-radio-group v-model="pointEditForm.picType">
              <el-radio :label="0">可见光</el-radio>
              <el-radio :label="1">红外</el-radio>
            </el-radio-group>
          </el-form-item>
        </el-form>
        <template #footer>
          <el-button @click="pointEditVisible = false">取消</el-button>
          <el-button type="primary" :loading="pointEditSaving" @click="savePointEdit">保存</el-button>
        </template>
      </el-dialog>
    </div>
  </div>
</template>

<script lang="ts" setup>
import { reactive, ref, computed, onMounted, watch } from 'vue'
import { Search, Refresh, Plus, Delete, Upload, Download } from '@element-plus/icons-vue'
import { downloadFile } from '/@/utils/common'
import { ElButton, ElCheckbox, ElDialog, ElForm, ElFormItem, ElMessageBox, ElInput, ElSelect, ElOption, ElUpload, ElMessage, ElRadioGroup, ElRadio } from 'element-plus'
import { bindEuaRoute, getPointList, getPointTree, deletePointListapi, importPointList, exportPointTemplate, exportPointDataFile, exportEuaPointDataFile, updatePointApi } from '/@/api/points'
import { getWaylineDetail, getWaylineFiles } from '/@/api/wayline'
import { ELocalStorageKey } from '/@/types'
import { DEVICE_NAME } from '/@/types/device'
import { WaylineFile } from '/@/types/wayline'

// 表单
const queryForm = reactive({
  pointName: '',
  id: '',
  picType: '',
  waylineId: '',
  subCode: '',
  areaName: '',
  bayName: '',
  deviceName: '',
  componentName: ''
})

const paginationProp = reactive({
  pageSizeOptions: ['10', '20', '40'],
  pageSize: 10,
  pageNo: 1,
  total: 0
})

// 导入点位
interface FileItem {
  uid: string;
  name?: string;
  status?: string;
  response?: string;
  url?: string;
}

const fileList = ref<FileItem[]>([])
const prefixImportVisible = ref(false)
const prefixImporting = ref(false)
const pointNamePrefix = ref('')
const prefixImportFile = ref<File | null>(null)
const prefixFileInput = ref<HTMLInputElement | null>(null)
const prefixImportError = ref('')

function resetPrefixImport () {
  pointNamePrefix.value = ''
  prefixImportFile.value = null
  prefixImportError.value = ''
  if (prefixFileInput.value) prefixFileInput.value.value = ''
}

function closePrefixImport (done: () => void) {
  if (prefixImporting.value) return
  resetPrefixImport()
  done()
}

function selectPrefixImportFile (event: Event) {
  prefixImportFile.value = (event.target as HTMLInputElement).files?.[0] || null
  prefixImportError.value = ''
}

async function submitPrefixImport () {
  if (prefixImporting.value) return
  const prefix = pointNamePrefix.value.trim()
  const file = prefixImportFile.value
  prefixImportError.value = ''
  if (!prefix) {
    prefixImportError.value = '请输入点位名称前缀'
    return
  }
  if (!file || !file.size) {
    prefixImportError.value = '请选择要上传的文件'
    return
  }
  if (!/\.(xlsx|xls)$/i.test(file.name)) {
    prefixImportError.value = '只支持.xlsx或.xls格式的Excel文件'
    return
  }
  const fileData = new FormData()
  fileData.append('file', file, file.name)
  fileData.append('pointNamePrefix', prefix)
  prefixImporting.value = true
  try {
    const result = await importPointList(fileData)
    const message = typeof result === 'string' ? result : result?.message
    if (!message || !/成功:\s*\d+\s*条，失败:\s*0\s*条/.test(message)) {
      prefixImportError.value = message || '导入失败，请稍后重试'
      return
    }
    ElMessage.success(message)
    resetPrefixImport()
    prefixImportVisible.value = false
    getPoinntList()
  } catch (error: any) {
    prefixImportError.value = error?.response?.data || error?.message || '导入失败，请稍后重试'
  } finally {
    prefixImporting.value = false
  }
}
// 表格
const tableData = ref([])

const selectRows = ref([])
const pointTableRef = ref()
const selectedPointRows = computed(() => tableData.value.filter(row => selectRows.value.includes(row.id)))
const euaBindVisible = ref(false)
const euaBinding = ref(false)
const euaRouteName = ref('')
const euaBindIds = ref<number[]>([])
const pointsLoading = ref(false)
let pointListRequest = 0
watch(queryForm, clearPointSelection, { flush: 'sync' })

function clearPointSelection () {
  selectRows.value = []
  pointTableRef.value?.clearSelection()
}

function showEuaBind (rows: any[]) {
  if (!rows.length || euaBinding.value || pointsLoading.value) return
  euaBindIds.value = rows.map(row => row.id)
  const name = rows[0].eua_route_name || ''
  euaRouteName.value = rows.every(row => (row.eua_route_name || '') === name) ? name : ''
  euaBindVisible.value = true
}

function closeEuaBind (done: () => void) {
  if (!euaBinding.value) done()
}

async function saveEuaBind () {
  if (euaBinding.value) return
  const name = euaRouteName.value.trim()
  if (!name || name.length > 255) {
    ElMessage.warning('请输入1到255个字符的EUA航线名称')
    return
  }
  euaBinding.value = true
  try {
    const res = await bindEuaRoute({ ids: [...euaBindIds.value], euaRouteName: name })
    if (res.code !== 0) {
      ElMessage.error(res.message || '绑定失败')
      return
    }
    ElMessage.success('绑定成功')
    euaBindVisible.value = false
    await getPoinntList()
  } catch {
    ElMessage.error('绑定失败，请稍后重试')
  } finally {
    euaBinding.value = false
  }
}

const workspaceId = localStorage.getItem(ELocalStorageKey.WorkspaceId) || ''
const waylineDetailVisible = ref(false)
const waylineDetailLoading = ref('')
const waylineDetail = ref<WaylineFile | null>(null)
const exportingPointData = ref(false)
const exportingEuaData = ref(false)
const pointTreeRef = ref()
const pointTreeData = ref([])
const pointTreeProps = {
  label: 'label',
  children: 'children'
}

onMounted(() => {
  getPointTreeData()
  getPoinntList()
  loadWaylineOptions()
})

async function getPointTreeData () {
  const res = await getPointTree()
  if (res.code === 0) {
    pointTreeData.value = res.data || []
  }
}

// 获取风机信息查询
async function getPoinntList () {
  const request = ++pointListRequest
  pointsLoading.value = true
  clearPointSelection()
  try {
    const res = await getPointList({ ...paginationProp, ...queryForm })
    if (request !== pointListRequest) return
    if (res.code !== 0) {
      ElMessage.error(res.message || '点位列表加载失败')
      return
    }
    clearPointSelection()
    tableData.value = res.data.list
    paginationProp.total = res.data.pagination.total
  } catch (error) {
    if (request === pointListRequest) ElMessage.error('点位列表加载失败，请稍后重试')
  } finally {
    if (request === pointListRequest) pointsLoading.value = false
  }
}

// 重置查询
function handleRest () {
  queryForm.pointName = ''
  queryForm.id = ''
  queryForm.picType = ''
  queryForm.waylineId = ''
  clearTreeQuery()
  pointTreeRef.value?.setCurrentKey(null)
  getPoinntList()
}

function clearTreeQuery () {
  queryForm.subCode = ''
  queryForm.areaName = ''
  queryForm.bayName = ''
  queryForm.deviceName = ''
  queryForm.componentName = ''
}

function handlePointTreeClick (data) {
  clearTreeQuery()
  queryForm.pointName = ''
  queryForm.id = ''
  const filter = data?.filter || {}
  queryForm.subCode = filter.subCode || ''
  queryForm.areaName = filter.areaName || ''
  queryForm.bayName = filter.bayName || ''
  queryForm.deviceName = filter.deviceName || ''
  queryForm.componentName = filter.componentName || ''
  queryForm.pointName = filter.pointName || ''
  paginationProp.pageNo = 1
  getPoinntList()
}

async function showWaylineDetail (row) {
  const waylineId = row?.wayline_id
  if (!waylineId) {
    ElMessage.warning('当前点位未关联航线')
    return
  }
  if (!workspaceId) {
    ElMessage.warning('未获取到工作空间信息')
    return
  }
  waylineDetailLoading.value = waylineId
  try {
    const res = await getWaylineDetail(workspaceId, waylineId)
    if (res.code !== 0 || !res.data) {
      ElMessage.warning('未查询到关联航线')
      return
    }
    waylineDetail.value = res.data
    waylineDetailVisible.value = true
  } finally {
    waylineDetailLoading.value = ''
  }
}

// ================ 点位编辑 ================
const pointEditVisible = ref(false)
const pointEditSaving = ref(false)
const waylineOptions = ref<any[]>([])
const waylineOptionsLoading = ref(false)
const editingPointId = ref<number | null>(null)
const pointEditForm = reactive({
  areaName: '',
  bayName: '',
  deviceName: '',
  componentName: '',
  waylineId: '',
  waylinePointPos: '',
  picType: 0
})

// 航线 id → 名称映射，列表"关联航线名称"列使用
const waylineNameMap = computed(() => {
  const map: Record<string, string> = {}
  waylineOptions.value.forEach(wayline => {
    map[wayline.id] = wayline.name || wayline.id
  })
  return map
})

function getWaylineName (waylineId?: string) {
  if (!waylineId) {
    return ''
  }
  // 找不到映射时回退显示 id，避免空白
  return waylineNameMap.value[waylineId] || waylineId
}

const waylineSearchInput = ref('')
const waylineSearch = ref('')

// 点击"查询"或回车后才应用筛选
function applyWaylineSearch () {
  waylineSearch.value = waylineSearchInput.value.trim()
}

// 按名称（或 id）筛选航线
const filteredWaylineOptions = computed(() => {
  const keyword = waylineSearch.value.trim().toLowerCase()
  if (!keyword) {
    return waylineOptions.value
  }
  return waylineOptions.value.filter(wayline =>
    (wayline.name || '').toLowerCase().includes(keyword) ||
    (wayline.id || '').toLowerCase().includes(keyword)
  )
})

// 拉取全部航线供下拉选择（大分页一次取全）
async function loadWaylineOptions () {
  if (!workspaceId) {
    return
  }
  waylineOptionsLoading.value = true
  try {
    const res = await getWaylineFiles(workspaceId, { page: 1, page_size: 200 })
    if (res.code === 0) {
      waylineOptions.value = res.data?.list || []
    }
  } finally {
    waylineOptionsLoading.value = false
  }
}

function showPointEdit (row) {
  editingPointId.value = row.id
  pointEditForm.areaName = row.area_name || ''
  pointEditForm.bayName = row.bay_name || ''
  pointEditForm.deviceName = row.device_name || ''
  pointEditForm.componentName = row.component_name || ''
  pointEditForm.waylineId = row.wayline_id || ''
  pointEditForm.waylinePointPos = row.wayline_point_pos || ''
  pointEditForm.picType = row.pic_type ?? 0
  waylineSearchInput.value = ''
  waylineSearch.value = ''
  pointEditVisible.value = true
  if (waylineOptions.value.length === 0) {
    loadWaylineOptions()
  }
}

async function savePointEdit () {
  if (!editingPointId.value) {
    return
  }
  if (!pointEditForm.areaName.trim() || !pointEditForm.bayName.trim() || !pointEditForm.deviceName.trim() || !pointEditForm.componentName.trim()) {
    ElMessage.warning('层级名称不能为空')
    return
  }
  pointEditSaving.value = true
  try {
    const res = await updatePointApi({
      id: editingPointId.value,
      areaName: pointEditForm.areaName.trim(),
      bayName: pointEditForm.bayName.trim(),
      deviceName: pointEditForm.deviceName.trim(),
      componentName: pointEditForm.componentName.trim(),
      waylineId: pointEditForm.waylineId || '',
      waylinePointPos: pointEditForm.waylinePointPos.trim(),
      picType: pointEditForm.picType
    })
    if (res.code !== 0) {
      return
    }
    ElMessage.success('更新成功')
    pointEditVisible.value = false
    getPoinntList()
  } finally {
    pointEditSaving.value = false
  }
}

function formatTime (time?: number) {
  return time ? new Date(time).toLocaleString() : '-'
}

function formatPayloadNames (payloadKeys?: string[]) {
  if (!payloadKeys || payloadKeys.length === 0) {
    return '-'
  }
  return payloadKeys.map(key => DEVICE_NAME[key] || key).join('、')
}

/**
 * 导出点位填报模板
 */
async function downloadTemplate () {
  try {
    const res = await exportPointTemplate()
    if (!res) {
      ElMessage.error('系统异常,下载报告失败!')
      return
    }
    const data = new Blob([res])
    downloadFile(data, '点位模板.xlsx')
  } catch (error) {

  }
}

/**
 * 导入点位
 */

function beforeUpload (file: FileItem) {
  fileList.value = [file]
  return true
}

const uploadFile = async () => {
  fileList.value.forEach(async (file: FileItem) => {
    const fileData = new FormData()
    fileData.append('file', file, file.name)
    await importPointList(fileData).then((res) => {
      ElMessage.success('导入成功!')
    }).finally(() => {
      fileList.value = []
      getPoinntList()
    })
  })
}

/**
 * 删除点位
 */

function handleSelectionChange (val) {
  selectRows.value = val.map(item => item.id)
}

async function handleDelete () {
  try {
    const obj = { ids: selectRows.value }
    if (selectRows.value.length === 0) {
      ElMessage.warning('请选择要删除的数据！')
      return
    }
    ElMessageBox.confirm('确定要删除点位吗?', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
      .then(async () => {
        const res = await deletePointListapi(obj)
        if (res.code !== 0) {
          return
        }
        ElMessage.success('删除成功!')
        await getPoinntList()
      })
  } catch (error) {

  }
}

/**
 * 分页查询
 */

function handleSizeChange (val: number) {
  paginationProp.pageSize = val
  getPoinntList()
}
function handleCurrentChange (val: number) {
  paginationProp.pageNo = val
  getPoinntList()
}

/** 按模板导出当前筛选条件下的全部点位 */
async function exportPointData () {
  exportingPointData.value = true
  try {
    const result = await exportPointDataFile(queryForm)
    if (!result) {
      ElMessage.error('点位数据导出失败')
      return
    }
    downloadFile(new Blob([result], { type: 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet' }), '点位数据.xlsx')
    ElMessage.success('点位数据导出成功')
  } catch (error) {
    ElMessage.error('点位数据导出失败')
  } finally {
    exportingPointData.value = false
  }
}

async function exportEuaPointData () {
  exportingEuaData.value = true
  try {
    const result = await exportEuaPointDataFile(queryForm)
    if (!result) { ElMessage.error('EUA点位导出失败'); return }
    downloadFile(new Blob([result], { type: 'application/zip' }), 'EUA点位导出.zip')
    ElMessage.success('EUA点位导出成功')
  } catch { ElMessage.error('EUA点位导出失败') } finally { exportingEuaData.value = false }
}
</script>

<style lang="scss" scoped>
.wayline-panel {
    background: #3c3c3c;
    margin-left: auto;
    margin-right: auto;
    margin-top: 10px;
    height: 90px;
    width: 95%;
    font-size: 13px;
    border-radius: 2px;
    cursor: pointer;

    .title {
        display: flex;
        flex-direction: row;
        align-items: center;
        height: 30px;
        font-weight: bold;
        margin: 0px 10px 0 10px;
    }
}

.uranus-scrollbar {
    overflow: auto;
    scrollbar-width: thin;
    scrollbar-color: #c5c8cc transparent;
}

::v-deep .home-ant-input.ant-input-affix-wrapper .ant-input {
    background-color: black;
    color: #c5c8cc;
}

// 下拉框
.select-operation {
    margin-right: 10px;

    :deep(.el-select__placeholder) {
        font-size: 14px;
        font-weight: 500;
        color: #A8ABB2;
    }

    :deep(.el-select__wrapper) {

        // background: rgba(59, 116, 255, 0.15);
        background-color: #0B2756;
        // box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
        // border: 1px solid #719fff;
        // border-radius: 4px;
        width: 200px;
        height: 30px;
    }

    /**修改下拉图标颜色 */
    :deep(.el-select__caret) {
        color: #ffffff;
    }

    :deep(.el-select-dropdown) {
        background: #012b78;
        // box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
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

// 上传按钮
::v-deep .el-upload-dragger {
    background-color: #4874B3;
}

::v-deep .el-dialog__title {
    font-size: 18px;
    /* 修改为你想要的大小 */
    // font-weight: bold;
    color: white;
}

::v-deep .el-dialog {
    background-color: #0B2757;
    // background: rgba(59, 116, 255, 0.15);
    -webkit-box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
    box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
}

::v-deep .wayline-detail-dialog .el-dialog__body {
  padding: 8px 24px 24px;
}

.wayline-detail {
  color: #e6f1ff;
}

.detail-header {
  display: flex;
  align-items: center;
  gap: 14px;
  padding: 10px 0 20px;
  border-bottom: 1px solid rgba(117, 173, 255, 0.22);
}

.detail-route-icon {
  display: flex;
  align-items: center;
  justify-content: center;
  width: 44px;
  height: 44px;
  border-radius: 12px;
  color: #fff;
  font-size: 22px;
  font-weight: 700;
  background: linear-gradient(135deg, #25a8ff, #2455cc);
  box-shadow: 0 0 18px rgba(37, 168, 255, 0.42);
}

.detail-route-name {
  color: #fff;
  font-size: 18px;
  font-weight: 600;
  line-height: 28px;
}

.detail-route-id {
  color: #8eafd9;
  font-size: 12px;
  word-break: break-all;
}

.detail-grid {
  display: grid;
  grid-template-columns: repeat(2, minmax(0, 1fr));
  gap: 12px;
  padding-top: 18px;
}

.detail-card {
  min-height: 62px;
  padding: 12px 14px;
  border: 1px solid rgba(83, 151, 231, 0.28);
  border-radius: 8px;
  background: linear-gradient(135deg, rgba(28, 79, 145, 0.52), rgba(9, 37, 84, 0.72));
}

.detail-label {
  display: block;
  margin-bottom: 8px;
  color: #8eafd9;
  font-size: 12px;
}

.detail-card strong {
  display: block;
  color: #f4f8ff;
  font-size: 14px;
  font-weight: 500;
  line-height: 20px;
  word-break: break-word;
}

.container {
    height: 100%;
    width: 100%;
    min-width: 0;
    min-height: 0;
    box-sizing: border-box;
    // min-width: 1500px;
    // padding: 10px;
    display: flex;
    flex-direction: column;
    /* 垂直排列 */

}

.table-container {
    flex-grow: 1;
    min-width: 0;
    min-height: 0;
    overflow: hidden;
    height: 100%;
    display: flex;
    flex-direction: column;
}

// 表格撑满容器纵向：内部包装层 flex 拉伸，行数不足时空区域仍属于表格
.point-table {
    flex: 1;
    min-height: 0;
    // el-table 默认白底，行数不足时拉伸区域会露白，统一为主题底色
    background-color: #011C4B;
    min-width: 0;
    width: 100%;
}

.ellipsis {
  display: -webkit-box;
  -webkit-box-orient: vertical;
  -webkit-line-clamp: 5; /* 限制显示行数 */
  overflow: hidden;
  text-overflow: ellipsis;
}

// 下拉框
.select-operation {
    :deep(.el-select__placeholder) {
        color: rgba(255, 255, 255, 1);
        font-size: 14px;
        font-family: Google Sans-Medium;
        font-weight: 500;
    }

    :deep(.el-select__wrapper) {

        // background: rgba(59, 116, 255, 0.15);
        background-color: #0B2756;
        // box-shadow: inset 0px 0px 2px 2px rgba(34, 135, 255, 0.5);
        box-shadow: 0px 0px 2px 2px rgba(34, 135, 255, 0.5);
        // border: 1px solid #719fff;
        // border-radius: 4px;
        width: 200px;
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

// 操作部分
.operation {
    display: flex;
    flex-shrink: 0;
    // justify-items: center; /* 这里可能是错误的，flexbox 中应该使用 justify-content */
    align-items: center;
    /* 这个会确保 label 在垂直方向居中 */
    background-color: rgba(1, 36, 98, 1);
    border-radius: 4px;
    min-height: 60px;
    padding-top: 15px;
    padding-left: 10px;
    margin: 31px 12px 0 12px;

    .label {
        height: 60px;
        display: flex;
        /* 这个可以保留，确保子元素居中 */
        align-items: center;
        /* 垂直居中 */
        justify-content: center;
        /* 水平居中 */
        color: rgba(255, 255, 255, 1);
        font-size: 14px;
        font-family: Google Sans-Medium;
        font-weight: 500;
        margin: 0 10px 0 30px;
    }

    .new_btn {
        background-image: linear-gradient(180deg,
                rgba(70, 145, 217, 1) 0,
                rgba(21, 81, 181, 1) 100%);
        border-radius: 4px;
        height: 30px;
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

    .new_btn1 {
        background-image: linear-gradient(180deg,
                rgba(248, 212, 94, 1) 0,
                rgba(227, 157, 6, 1) 100%);
        border-radius: 4px;
        height: 30px;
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

    .new_btn2 {
        background-image: linear-gradient(180deg,
                rgb(246, 164, 132) 0,
                rgb(190, 64, 22) 100%);
        border-radius: 4px;
        height: 30px;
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

.content {
    margin: 15px 12px 0 12px;
    flex: 1;
    min-height: 0;
    display: flex;
    flex-direction: column;
    overflow: hidden;
}

.point-content {
    display: grid;
    grid-template-columns: 220px minmax(0, 1fr);
    grid-template-rows: minmax(0, 1fr) auto;
    gap: 12px;
    min-height: 0;
    min-width: 0;
    overflow: hidden;
    flex: 1;
    height: auto;
}

.point-tree-panel {
    grid-row: 1;
    min-width: 0;
    overflow: hidden;
    border: 1px solid rgba(54, 134, 255, 0.32);
    border-radius: 6px;
    background: rgba(1, 36, 98, 0.72);
    box-shadow: inset 0 0 14px rgba(34, 135, 255, 0.22);
}

.point-tree-title {
    height: 42px;
    line-height: 42px;
    padding: 0 14px;
    color: #fff;
    font-size: 16px;
    font-weight: 600;
    border-bottom: 1px solid rgba(82, 151, 255, 0.28);
    background: linear-gradient(90deg, rgba(0, 57, 154, 0.86), rgba(5, 32, 75, 0.72));
}

.point-tree {
    box-sizing: border-box;
    height: calc(100% - 42px);
    overflow: auto;
    padding: 8px 6px 12px 4px;
    color: #dcecff;
    background: transparent;
}

:deep(.point-tree .el-tree-node__content) {
    height: 30px;
    color: #dcecff;
    border-radius: 4px;
}

:deep(.point-tree .el-tree-node__content:hover),
:deep(.point-tree .el-tree-node.is-current > .el-tree-node__content) {
    color: #fff;
    background: rgba(34, 100, 167, 0.74);
}

:deep(.point-tree .el-tree-node__expand-icon) {
    color: #8ec8ff;
}

.tree-node-label {
    display: inline-block;
    max-width: 150px;
    overflow: hidden;
    text-overflow: ellipsis;
    white-space: nowrap;
    font-size: 13px;
}

.point-main-panel {
    min-width: 0;
    min-height: 0;
    height: 100%;
    overflow: hidden;
}

.item1 {
    display: flex;
    justify-items: center;
    align-items: center;
}

.btn {
    border: 2px solid #1299C3;
    background: linear-gradient(to top, #11B4FB, #023956);
    color: rgba(255, 255, 255, 0.762);
}

:deep(.btn1) {
    border: 2px solid #1299C3;
    background: linear-gradient(to top, #11B4FB, #023956);
    color: rgba(255, 255, 255, 0.762);
}

::v-deep .home-ant-input.ant-input-affix-wrapper .ant-input {
    background-color: black;
    color: #c5c8cc;
}

.live {
    position: absolute;
    z-index: 1;
    left: 0;
    top: 400px;
    margin-left: 345px;

    text-align: center;
    width: 1000px;
    height: 420px;
    background: #232323;
}

/* 公共按钮样式 */
.custom-btn {
    background-color: rgba(51, 122, 255, 0.12);
    height: 28px;
    border: 1px solid rgba(0, 64, 147, 1);
    margin: 7px;
}

/* 编辑按钮 */
.edit-btn {
    @extend .custom-btn;
    width: 40px;
    margin-left: 7px;
}

.delete-btn {
    background-color: rgba(255, 92, 51, 0.19);
    border-radius: 4px;
    height: 28px;
    color: rgba(255, 215, 215, 1);
    border: 1px solid rgba(255, 132, 132, 1);
    width: 40px;
    margin: 7px;
}

.okbtn {
    background-color: rgba(7, 75, 208, 1);
    // height: 40px;
    border: 1px solid rgba(0, 64, 147, 1);
}

.okbtn:hover {
    border: 1px solid rgba(0, 112, 209, 1);
}

.nobtn {
    background-color: rgba(255, 255, 255, 0.05);
    // height: 40px;
    border: 1px solid rgba(206, 227, 255, 0.42);
}

.action-buttons {
    display: flex;
    /* 使用 flex 布局 */
    gap: 8px;
    /* 按钮之间的间距 */
    justify-content: flex-start;
    /* 如果需要调整对齐方式，可以改为 center 或 space-between */
    align-items: center;
    /* 垂直方向对齐 */
}

.custom-edit-btn,
.custom-delete-btn {
    margin: 0;
    /* 清除之前的外边距 */
    width: auto;
    /* 根据内容自适应宽度 */
}

.pagination-container {
    grid-column: 1 / 3;
    display: flex;
    justify-content: center;
    align-items: flex-start;
    min-height: 64px;
    box-sizing: border-box;
    padding-top: 16px;
}

// 输入框
:deep(.el-input) {
    --el-input-border-color: #1d4292;
}

:deep(.el-input__wrapper) {
    background-color: #0B2756;
    // box-shadow: 0px 0px 2px 2px rgba(34, 135, 255, 0.5);
}

:deep(.el-select__wrapper) {
    background-color: #0B2756;
    box-shadow: 0 0 0 1px #163474 inset;
    color: aliceblue;
}

.tablelw1 {
    // margin: 0;
    // padding: 16px;
    max-height: 600px;
    overflow-y: auto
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

::v-deep .el-table td {
    border: 2px solid #01123288;
    /* 设置列的边框颜色和粗细 */
    font-size: 16px;
    font-weight: 500;
}

// 表格样式
::v-deep .el-table {
    .cell {
        text-align: center;
    }
}

// // 表头大小
::v-deep .el-table th {
    height: 50px;
    font-size: 16px !important;
    /* 如果你需要修改表头字体大小，设置一个不同的大小 */
    color: rgba(255, 255, 255, 1);
    background-color: #00399A;
    border-left: 2px #01123288 solid;
    border-bottom: 2px #01123288 solid !important;
}

/* // 修改高亮当前行颜色 */
::v-deep .el-table tbody tr:hover>td {
    background: rgba(0, 114, 245, 0.6) !important;
}

/* // 斑马线颜色 */

::v-deep .el-table--striped .el-table__body tr.el-table__row--striped td {
    background: rgba(0, 45, 120, 1);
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

// 固定列表头
:deep(.el-table__header-wrapper tr th.el-table-fixed-column--right){
  background-color: #00399A;
}
// 表格最后一条白线
:deep .el-table__inner-wrapper::before {
    height: 0;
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
    background-color: #124AAD !important; // 修改默认的背景色
    color: #fff;
}
:deep(.el-pager li.is-active){
  color:#11B4FB !important;
}

::v-deep el-pager {
    background-color: #0B2756;
}

//弹窗====================================================================
/* 修改标题的样式 */
.substation-title {
    font-size: 16px;
    /* 修改标题的字体大小 */
    // font-weight: bold;
    /* 加粗字体 */
    color: white;
    /* 设置标题的颜色 */
    // margin-bottom: 0px;
    /* 设置标题和下拉框的间距 */
    display: block;
    /* 让标题独占一行 */
}

/* 修改下拉框的样式 */
.substation-select {
    background-color: #154480;
    margin-bottom: 20px;

    font-size: 14px;
    /* 设置字体大小 */
    color: #333;
    /* 设置字体颜色 */
}

/* 下拉框的选项样式 */
.substation-select .el-select-dropdown {
    border-radius: 4px;
    // border: 1px solid #ccc;
}

/* 增加下拉框 hover 的效果 */
.substation-select .el-select-dropdown__item:hover {
    background-color: #154480;
    color: #409EFF;
    /* Hover时的字体颜色 */
}

:deep(.el-form-item__label) {
    color: white;
}

::v-deep .el-input__inner {
    color: white;
}
</style>
