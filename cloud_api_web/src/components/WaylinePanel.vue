<template>
  <div class="container">
    <!-- <div class="header">航线管理</div> -->
    <div class="operation">
      <el-form :inline="true" :model="queryForm" label-position="right">
        <el-form-item label="航线名称:" prop="name">
          <el-input
            v-model="queryForm.name"
            placeholder="请输入航线名称"
            class="custom-input"
          ></el-input>
        </el-form-item>
        <el-form-item label="航线ID:" prop="waylineId">
          <el-input
            v-model="queryForm.waylineId"
            placeholder="请输入航线ID"
            class="custom-input"
          ></el-input>
        </el-form-item>
        <el-form-item>
          <!-- 查询按钮 -->
          <el-button
            class="new_btn"
            type="primary"
            :icon="Search"
            @click="getWaylines"
            >查询</el-button
          >

          <el-button
            class="new_btn1"
            type="primary"
            :icon="Refresh"
            @click="reset"
          >
            重置
          </el-button>

          <el-button
            class="new_btn1 delete-bg"
            type="primary"
            :icon="Delete"
            @click="batchDeleteWayline"
          >
            删除
          </el-button>
          <el-button
            class="new_btn iconfont icon-xinjianhangxian"
            type="primary"
            style="margin-left: 10px; width: 130px;"
            @click="showSelectDialog = true"
          >
            <span style="margin-left: 5px; font-size: 14px;">二维航线</span>
          </el-button>
          <router-link to="/wayline/cloud3d-editor">
            <el-button
              class="new_btn iconfont icon-xinjianhangxian"
              type="primary"
              style="margin-left: 10px; width: 160px;"
            >
              <span style="margin-left: 5px; font-size: 14px;">云渲染三维航线</span>
            </el-button>
          </router-link>
          <router-link to="/wayline/Model">
            <el-button
              class="new_btn iconfont icon-xinjianhangxian"
              type="primary"
              style="margin-left: 10px; width: 130px;"
            >
              <span style="margin-left: 5px; font-size: 14px;">三维航线</span>
            </el-button>
          </router-link>

          <el-button
            type="primary"
            style="margin-left: 10px;"
            :loading="batchImportRunning"
            :disabled="batchImportVisible || batchReportVisible"
            @click="openBatchImport"
          >
            批量导入航线
          </el-button>

          <el-button class="new_btn1" type="primary" style="margin-left: 10px;" @click="showConversionDialog = true">航线转换</el-button>
          <el-upload
            :before-upload="beforeUpload"
            :show-file-list="false"
            :http-request="uploadFile"
            style="display: inline-block;"
            ref="upload"
          >
            <el-button
              class="new_btn iconfont icon-daoruhangxian"
              type="primary"
              style="margin-left: 10px; width: 100px; margin-top: 2px;"
            >
              <span style="margin-left: 5px; font-size: 14px;">导入航线</span>
            </el-button>
          </el-upload>
        </el-form-item>
      </el-form>
    </div>
    <div>
      <el-dialog
        v-model="showSelectDialog"
        title="选择机型"
        center
        width="20%"
        class="selectDialog"
      >
        <div
          style="display: flex; justify-content: center; align-items:center;color: aliceblue;"
        >
          <span
            style="display: flex; justify-content: center;align-content: center; margin-right: 10px;"
            >无人机机型:</span
          >
          <el-cascader
            v-model="selectedDroneModel"
            :options="droneOption"
            @change="updateDroneOption"
            class="custom-select"
          />
        </div>
        <template #footer>
          <div class="dialog-footer">
            <el-button @click="showSelectDialog = false" class="nobtn"
              >取消</el-button
            >
            <router-link to="/wayline/createWayline">
              <el-button
                type="primary"
                @click="showSelectDialog = false"
                class="okbtn"
                >确定</el-button
              >
            </router-link>
          </div>
        </template>
      </el-dialog>
    </div>
    <div class="content">
      <div class="table-container">
        <el-table
          :data="waylinesData.data"
          stripe
          border
          table-layout="fixed"
          scrollbar-always-on
          style="min-width: 1500px"
          @selection-change="handleSelectionChange"
        >
          <el-table-column type="selection" width="55" />
          <el-table-column label="序号" align="center" width="60">
            <template #default="scope">
              {{ scope.$index + (paginationProp.current - 1) * paginationProp.pageSize + 1 }}
            </template>
          </el-table-column>
          <el-table-column label="航线编号" width="370" min-width="350" show-overflow-tooltip="true">
            <template #default="scope">
              <el-button link type="primary" class="wayline-id-copy" title="点击复制 ID" @click.stop="copyWaylineId(scope.row.id)">{{ scope.row.id }}</el-button>
            </template>
          </el-table-column>
          <el-table-column label="航线名称" width="360" min-width="320" show-overflow-tooltip="true">
            <template #default="scope">
              <div class="wayline-name" :title="scope.row.name">{{ scope.row.name }}</div>
            </template>
          </el-table-column>
          <!-- <el-table-column label="专业类型">
            <template #default="scope">
              <div class="ellipsis">{{ scope.row.major_type }}</div>
            </template>
          </el-table-column> -->
          <el-table-column label="更新时间">
            <template #default="scope">
              <div class="ellipsis">
                {{ new Date(scope.row.update_time).toLocaleString() }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="无人机">
            <template #default="scope">
              <div class="ellipsis">
                {{ DEVICE_NAME[scope.row.drone_model_key] }}
              </div>
            </template>
          </el-table-column>
          <el-table-column label="相机">
            <template #default="scope">
              <div class="ellipsis">
                {{ DEVICE_NAME[scope.row.payload_model_keys] }}
              </div>
            </template>
          </el-table-column>

          <el-table-column label="操作" width="420" align="center">
            <template #default="scope">
              <div class="action-buttons">
                <el-button
                  size="small"
                  link
                  type="primary"
                  class="download"
                  @click="downloadWayline(scope.row.id, scope.row.name)"
                  >下载</el-button
                >
                <el-button
                  size="small"
                  link
                  type="primary"
                  class="preview"
                  @click="openDrag(scope.row.id, scope.row.template_types[0])"
                  >预览</el-button
                >
                <el-button
                  size="small"
                  link
                  type="primary"
                  class="cloud3d-edit-btn"
                  :loading="editingWaylineId === scope.row.id"
                  @click="openCloud3dEdit(scope.row)"
                  >三维编辑</el-button
                >
                <el-button
                  size="small"
                  link
                  type="primary"
                  class="bound-plan-btn"
                  @click="showBoundPlans(scope.row)"
                  >所属计划</el-button
                >
                <el-button
                  size="small"
                  link
                  type="primary"
                  class="wayliedit"
                  :loading="editing2DId === scope.row.id"
                  @click="editDrag(scope.row.id, scope.row.name, scope.row.template_types[0])"
                  >编辑</el-button
                >
                <!-- <el-button size="small" type="text" @click="downloadWayline(scope.row.id, scope.row.name)">查看</el-button> -->
                <el-popconfirm
                  width="220"
                  confirm-button-text="确定"
                  cancel-button-text="不，谢谢"
                  icon-color="#626AEF"
                  title="航线文件一旦删除就无法恢复,是否继续？"
                  @confirm="deleteWayline(scope.row.id)"
                >
                  <template #reference>
                    <el-button size="small" link type="primary" class="delete"
                      >删除</el-button
                    >
                  </template>
                </el-popconfirm>
              </div>
            </template>
          </el-table-column>
        </el-table>
      </div>
    </div>
    <div class="pagination-container">
      <!-- 分页 -->
      <el-pagination
        v-model:current-page="paginationProp.current"
        v-model:page-size="paginationProp.pageSize"
        :page-sizes="paginationProp.pageSizeOptions"
        :total="paginationProp.total"
        layout="total, sizes, prev, pager, next, jumper"
        @size-change="handleSizeChange"
        @current-change="handleCurrentChange"
      ></el-pagination>
    </div>
    <!-- 弹窗 -->
    <el-dialog
      v-model="showMap"
      title="航线预览"
      width="800px"
      style="height: 500px;"
    >
      <div class="live">
        <waylineMap ref="wayLineid"></waylineMap>
      </div>
    </el-dialog>
    <!-- 所属计划弹窗 -->
    <el-dialog
      v-model="boundPlansVisible"
      :title="`所属计划 - ${boundPlansRouteName || '航线'}`"
      width="860px"
    >
      <el-table :data="boundPlans" v-loading="boundPlansLoading" stripe max-height="420">
        <el-table-column label="序号" type="index" width="60" align="center" />
        <el-table-column prop="name" label="计划名称" show-overflow-tooltip />
        <el-table-column prop="plan_id" label="计划ID" show-overflow-tooltip />
        <el-table-column label="计划类型" width="130">
          <template #default="scope">
            {{ PLAN_TYPE_NAME[scope.row.plan_type] || scope.row.plan_type }}
          </template>
        </el-table-column>
        <el-table-column label="执行方式" width="100">
          <template #default="scope">
            {{ scope.row.task_type === 0 ? '立即执行' : '定时执行' }}
          </template>
        </el-table-column>
        <el-table-column label="创建时间" width="170">
          <template #default="scope">
            {{ scope.row.create_time ? new Date(scope.row.create_time).toLocaleString() : '-' }}
          </template>
        </el-table-column>
      </el-table>
      <el-empty v-if="!boundPlansLoading && boundPlans.length === 0" description="该航线暂未绑定任何计划" />
    </el-dialog>
  </div>
  <WaylineConversionDialog v-model="showConversionDialog" />
  <el-dialog
    v-model="batchImportVisible"
    title="批量导入航线"
    width="640px"
    append-to-body
    :close-on-click-modal="false"
    :close-on-press-escape="!batchImportRunning"
    :show-close="!batchImportRunning"
  >
    <p>选择一份或多份 KMZ 航线，逐份导入。单个文件失败不会影响后续文件。</p>
    <el-button v-if="!batchImportRunning" type="primary" @click="chooseBatchFiles">选择 KMZ 文件</el-button>
    <span v-else>正在导入：{{ batchCompleted }} / {{ batchTotal }}（当前：{{ batchCurrentFile }}）</span>
    <p v-if="!batchImportRunning" class="batch-import-hint">可一次选择多份文件，也可再次选择追加。已选择 {{ batchFiles.length }} 份。</p>
    <div v-if="batchFiles.length" class="batch-import-files">
      <span v-for="item in batchFiles" :key="item.uid" class="batch-import-file">
        {{ item.name }}
        <button v-if="!batchImportRunning" type="button" :aria-label="`移除 ${item.name}`" @click="removeBatchFile(item.uid)">×</button>
      </span>
      <el-button v-if="!batchImportRunning && batchFiles.length > 1" link type="primary" @click="batchFiles = []">清空选择</el-button>
    </div>
    <template #footer>
      <el-button :disabled="batchImportRunning" @click="batchImportVisible = false">取消</el-button>
      <el-button type="primary" :loading="batchImportRunning" :disabled="batchImportRunning || batchFiles.length === 0" @click="startBatchImport">
        开始导入{{ batchFiles.length ? `（${batchFiles.length} 份）` : '' }}
      </el-button>
    </template>
  </el-dialog>
  <el-dialog
    v-model="batchReportVisible"
    title="批量导入结果"
    width="680px"
    append-to-body
    :close-on-click-modal="false"
    :close-on-press-escape="!batchImportRunning"
    :show-close="!batchImportRunning"
  >
    <p v-if="batchImportRunning">正在导入：{{ batchCompleted }} / {{ batchTotal }}，剩余 {{ batchTotal - batchCompleted }} 份，尚未完成。</p>
    <p v-if="batchTotal">
      {{ batchImportRunning ? '当前已处理' : '共导入' }} {{ batchReportItems.length }} 份，成功 {{ batchSuccessCount }} 份，失败 {{ batchFailureCount }} 份。
    </p>
    <el-table v-if="batchReportItems.length" :data="batchReportItems" border max-height="360" row-key="uid">
      <el-table-column prop="name" label="文件" min-width="200" show-overflow-tooltip />
      <el-table-column label="结果" width="82">
        <template #default="{ row }">
          <span :class="row.success ? 'batch-import-success' : 'batch-import-failure'">{{ row.success ? '成功' : '失败' }}</span>
        </template>
      </el-table-column>
      <el-table-column prop="message" label="说明" min-width="240" />
    </el-table>
    <template #footer>
      <el-button v-if="batchReportVisible && !batchImportRunning && batchFiles.length" @click="startBatchImport">重试剩余失败文件（{{ batchFiles.length }} 份）</el-button>
      <el-button :loading="batchImportRunning" :disabled="batchImportRunning" @click="batchReportVisible = false">关闭</el-button>
    </template>
  </el-dialog>
</template>

<script lang="ts" setup>
import { reactive } from '@vue/reactivity'
import WaylineConversionDialog from './wayline/WaylineConversionDialog.vue'
import { message } from 'ant-design-vue'
import { ElButton, ElDialog, ElUpload, ElMessageBox, ElMessage } from 'element-plus'
import { onMounted, onUpdated, ref, computed, nextTick } from 'vue'
import { TableState } from 'ant-design-vue/lib/table/interface'
import { bindWaylineAndSub, getLocation, deleteWaylineFile, downloadWaylineFile, getWaylineFiles, importKmzFile, batchDeleteWaylineFile, searchWaylineFiles, gethWaylineInfo, editWaylineInfo, importSubKmzFile, getFlyWaylinePlan } from '/@/api/wayline'
import { openCloudWaylineEdit } from '/@/components/cloudRenderer/useCloudWaylineEdit'
import { ELocalStorageKey, ERouterName } from '/@/types'
import { Search, Refresh, Plus, Delete } from '@element-plus/icons-vue'
import { DEVICE_NAME } from '/@/types/device'
import { useMyStore } from '/@/store'
import { WaylineFile } from '/@/types/wayline'
import { downloadFile } from '/@/utils/common'
import { IPage } from '/@/api/http/type'
import { getRoot } from '/@/root'
import waylineMap from '/@/components/g-map/mapPanel.vue'
import { useRouter } from 'vue-router'
import { uuidv4 } from '/@/utils/uuid'
import { PostElementsBody } from '/@/types/mapLayer'
import { useGMapCover } from '/@/hooks/use-g-map-cover'
import { copyText } from '/@/utils/copy-text'
import { importKmzFiles } from './wayline/batchImportKmz'
import {
  generateLineContent,
  generatePointContent,
  generatePolyContent
} from '/@/utils/map-layer-utils'
const router = useRouter()
const searchValue = ref('') // 搜索内容
const loading = ref(false)
const editingWaylineId = ref('')
const store = useMyStore()
const useGMapCoverHook = useGMapCover(store)
const userId = ref(localStorage.getItem(ELocalStorageKey.UserId)!)
const workspaceId = localStorage.getItem(ELocalStorageKey.WorkspaceId)!
const body: IPage = {
  page: 1,
  total: -1,
  page_size: 10
}

const queryForm = reactive({
  name: '',
  waylineId: ''
})
// --------------------------------航线导入-------------------------------------------------------
const uploadWaylineId = ref(null)
const uploadWaylineName = ref(null)

// --------------------------------------------------------------------------------------------
const paginationProp = reactive({
  pageSizeOptions: ['10', '20', '30', '40'],
  showQuickJumper: true,
  showSizeChanger: true,
  pageSize: 10,
  current: 1,
  total: 0
})
const selectedData = ref([]) // 表格选中的记录
const waylinesData = reactive({
  data: [] as WaylineFile[]
})

async function copyWaylineId (id: string) {
  if (await copyText(id)) ElMessage.success('航线 ID 已复制')
  else ElMessage.error('复制失败，请检查浏览器权限')
}

const root = getRoot()

const deleteTip = ref(false)
const deleteWaylineId = ref<string>('')
const canRefresh = ref(true)

onMounted(() => {
  getWaylines()
})

// -----------------------------------------新建航线---选择无人机机型-----------------------------------------------------------------------------------------------------------------------
const droneOption = [
  {
    value: 89,
    label: 'M350 RTK'
  },
  {
    value: 60,
    label: 'M300 RTK'
  },
  {
    value: 67,
    label: 'M30/M30T',
    children: [
      {
        value: 0,
        label: 'Matrice 30(M30)'
      },
      {
        value: 1,
        label: 'Matrice 30T(M30T)'
      }
    ]
  },
  {
    value: 77,
    label: 'M3E/M3T/M3M',
    children: [
      {
        value: 0,
        label: 'DJI Mavic3行业版(M3E)'
      },
      {
        value: 1,
        label: 'DJI Mavic3红外版(M3T)'
      },
      {
        value: 2,
        label: 'DJI Mavic3多光谱版(M3M)'
      }
    ]
  },
  {
    value: 91,
    label: 'M3D/M3TD',
    children: [
      {
        value: 0,
        label: 'DJI Matrice 3D(M3D)'
      },
      {
        value: 1,
        label: 'DJI Matrice 3TD (M3TD)'
      }
    ]
  },
  {
    value: 100,
    label: 'M4D/M4TD',
    children: [
      {
        value: 0,
        label: 'DJI Matrice 4D(M4D)'
      },
      {
        value: 1,
        label: 'DJI Matrice 4TD(M4TD)'
      }
    ]
  }
]
const selectedDroneModel = ref(77)

const updateDroneOption = (value) => {
  const points = store.state.Points
  points[0].missionConfig.droneInfo.droneEnumValue = value[0]
  points[0].missionConfig.droneInfo.droneSubEnumValue = value[1]
}
const showSelectDialog = ref(false)
const showConversionDialog = ref(false)
const batchImportVisible = ref(false)
const batchReportVisible = ref(false)
const batchImportRunning = ref(false)
const batchTotal = ref(0)
const batchCompleted = ref(0)
const batchCurrentFile = ref('')
const batchFiles = ref<Array<{ uid: number; file: File; name: string }>>([])
const batchReportItems = ref<Array<{ uid: number; name: string; success: boolean; message: string }>>([])
const batchSuccessCount = computed(() => batchReportItems.value.filter(item => item.success).length)
const batchFailureCount = computed(() => batchReportItems.value.length - batchSuccessCount.value)
let nextBatchUid = 0
// ==========================================================================跳转到航点界面==========================================================================================================
// -----------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------

// 控制航线是否可视化
const showMap = ref(false)

const wayLineid = ref(null) // 节点
function openDrag (waylineId: string, Waylinetype: Number) {
  if (Waylinetype !== 0) {
    ElMessage({
      message: '暂不支持面状航线!.',
      type: 'warning',
    })
    return
  }
  showMap.value = true
  gethWaylineInfo(workspaceId, waylineId).then(res => {
    if (res.code !== 0) {
      return
    }
    wayLineid.value.WaylineInfo(res.data)
  })
  // wayLineid.value.WaylineInfo(id) // 通过 ref.value 访问子组件的方法
}

// 编辑二维航线：拉取解析后的航点数据，转换为编辑器结构，经 localStorage 桥接进入二维航线编辑器
const editing2DId = ref('')
function editDrag (waylineId: string, name: string, templateType: number) {
  if (templateType !== 0) {
    ElMessage({
      message: '暂不支持面状航线!.',
      type: 'warning',
    })
    return
  }
  editing2DId.value = waylineId
  editWaylineInfo(workspaceId, waylineId).then(res => {
    if (res.code !== 0) {
      editing2DId.value = ''
      return
    }
    try {
      const data = res.data || {}
      const missionConfig = data.missionConfig || {}
      const folder = data.folder || {}
      const placeMarks = folder.placeMarks || []
      const globalHeight = Number(folder.globalHeight)
      const globalSpeed = Number(folder.autoFlightSpeed)
      const elements = []
      placeMarks.forEach((pm: any, index: number) => {
        const coords = String(pm?.point?.coordinates || '').split(',')
        const lng = Number(coords[0])
        const lat = Number(coords[1])
        if (!Number.isFinite(lng) || !Number.isFinite(lat)) return
        const placemark: any = {}
        if (Number(pm.useGlobalHeight) === 1) {
          placemark.useGlobalHeight = 1
        } else {
          placemark.height = Number.isFinite(Number(pm.height)) ? Number(pm.height) : globalHeight
        }
        if (Number(pm.useGlobalSpeed) === 1) {
          placemark.useGlobalSpeed = 1
        } else {
          placemark.waypointSpeed = Number.isFinite(Number(pm.waypointSpeed)) ? Number(pm.waypointSpeed) : globalSpeed
        }
        if (Number(pm.useGlobalHeadingParam) === 1) {
          placemark.useGlobalHeadingParam = 1
        } else if (pm.waypointHeadingParam) {
          placemark.waypointHeadingParam = pm.waypointHeadingParam
        }
        if (Number(pm.useGlobalTurnParam) === 1) {
          placemark.useGlobalTurnParam = 1
        } else if (pm.waypointTurnParam) {
          placemark.waypointTurnParam = pm.waypointTurnParam
        }
        if (Number.isFinite(Number(pm.ellipsoidHeight))) placemark.ellipsoidHeight = Number(pm.ellipsoidHeight)
        if (Number.isFinite(Number(pm.gimbalPitchAngle))) placemark.gimbalPitchAngle = Number(pm.gimbalPitchAngle)
        if (pm.actionGroup && Array.isArray(pm.actionGroup.actionList) && pm.actionGroup.actionList.length) {
          placemark.actionGroup = { actionList: pm.actionGroup.actionList }
        }
        elements.push({
          id: uuidv4(),
          name: '航点' + index,
          is_distributed: true,
          resource: generatePointContent({ lng, lat }),
          Placemark: placemark
        })
      })
      if (!elements.length) {
        editing2DId.value = ''
        ElMessage({
          message: '该航线未解析到有效航点，无法编辑',
          type: 'warning',
        })
        return
      }
      localStorage.setItem('wayline', JSON.stringify({
        name,
        elements,
        missionConfig,
        folder
      }))
      localStorage.setItem('wayline_edit_meta', JSON.stringify({ waylineId, originalName: name }))
      router.push('/wayline/createWayline')
    } catch (e) {
      editing2DId.value = ''
      ElMessage({
        message: '航线数据解析失败，无法编辑',
        type: 'error',
      })
    }
  }).catch(() => {
    editing2DId.value = ''
  })
}

/**
 * 获取航线列表数据
 */
function getWaylines () {
  if (!canRefresh.value) {
    return
  }
  canRefresh.value = false
  getWaylineFiles(workspaceId, {
    page: body.page,
    page_size: body.page_size,
    order_by: 'update_time desc',
    ...queryForm
  }).then(res => {
    if (res.code !== 0) {
      return
    }
    waylinesData.data = res.data.list
    paginationProp.total = res.data.pagination.total
    paginationProp.current = res.data.pagination.page
  }).finally(() => {
    canRefresh.value = true
  })
}

function reset () {
  queryForm.name = ''
  queryForm.waylineId = ''
  getWaylines()
}

// 分页事件
function handleSizeChange (val: number) {
  paginationProp.pageSize = val

  paginationProp.current = 1 // 重置为第一页
  refreshData(paginationProp)
}
function handleCurrentChange (val: number) {
  paginationProp.current = val
  refreshData(paginationProp)
}
type Pagination = TableState['pagination']
function refreshData (page: Pagination) {
  body.page = page?.current!
  body.page_size = page?.pageSize!
  getWaylines()
}

function handleSelectionChange (val:any) {
  selectedData.value = val
}

/**
 * 单个删除航线
 * @param id
 */
function deleteWayline (id: string) {
  deleteWaylineId.value = id
  deleteWaylineFile(workspaceId, deleteWaylineId.value).then(res => {
    if (res.code === 0) {
      message.success('航线删除成功!')
    }
    deleteWaylineId.value = ''
    deleteTip.value = false
    body.total = 0
    body.page = 1
    waylinesData.data = []
    getWaylines()
  })
}

/**
 * 批量下载航线
 */
async function batchDeleteWayline () {
  try {
    if (selectedData.value.length === 0) {
      ElMessage.warning('请选择要删除的数据!')
      return
    }
    const obj = selectedData.value.map(item => item.id)
    ElMessageBox.confirm('确定要删除选中的数据吗?', '提示', {
      confirmButtonText: '确定',
      cancelButtonText: '取消',
      type: 'warning'
    })
      .then(async () => {
        const res = await batchDeleteWaylineFile(workspaceId, obj)
        if (res.code !== 0) {
          return
        }
        ElMessage.success('删除成功!')
        await getWaylines()
      })
  } catch (e) {

  }
}

//  selectedData

/**
 * 下载航线
 * @param waylineId
 * @param fileName
 */
function downloadWayline (waylineId: string, fileName: string) {
  loading.value = true
  downloadWaylineFile(workspaceId, waylineId).then(res => {
    if (!res) {
      return
    }
    const data = new Blob([res], { type: 'application/zip' })
    downloadFile(data, fileName + '.kmz')
  }).finally(() => {
    loading.value = false
  })
}

/**
 * 查询航线绑定的飞行计划（遍历全部计划类型后按 file_id 过滤）
 */
const PLAN_TYPE_NAME: Record<string, string> = {
  0: '航点航线计划',
  1: '风机计划',
  2: '兴趣点环绕计划',
  3: '普通航线计划',
  4: '光伏计划'
}
const boundPlansVisible = ref(false)
const boundPlansLoading = ref(false)
const boundPlansRouteName = ref('')
const boundPlans = ref<any[]>([])

async function showBoundPlans (row: { id: string; name?: string }) {
  if (!row?.id) {
    ElMessage.error('航线 ID 无效')
    return
  }
  boundPlansVisible.value = true
  boundPlansLoading.value = true
  boundPlansRouteName.value = row.name || ''
  boundPlans.value = []
  const results: any[] = []
  const planTypes = ['0', '1', '2', '3', '4']
  const responses = await Promise.all(planTypes.map(plan_type => getFlyWaylinePlan({
    plan_type,
    page: 1,
    page_size: 1000,
    name: '',
    planId: '',
    taskType: ''
  }).catch(() => null)))
  responses.forEach(res => {
    if (!res || res.code !== 0 || !res.data?.list) return
    res.data.list.forEach((plan: any) => {
      if (plan.file_id === row.id) {
        results.push(plan)
      }
    })
  })
  boundPlans.value = results
  boundPlansLoading.value = false
}

/**
 * 三维编辑：下载 KMZ → 前端本地解析 → 映射云渲染 waypoints → 进入 cloud3d-editor
 * 不调用后端 getKmzWaypointWayLineInfo（避免后端 Integer.parseInt 小数崩溃）
 */
async function openCloud3dEdit (row: { id: string; name?: string; template_types?: number[] }) {
  if (!row?.id) {
    ElMessage.error('航线 ID 无效')
    return
  }
  if (editingWaylineId.value) return
  editingWaylineId.value = row.id
  try {
    await openCloudWaylineEdit({ router, waylineId: row.id, routeName: row.name || '' })
  } finally {
    editingWaylineId.value = ''
  }
}

function selectRoute (wayline: WaylineFile) {
  // console.log('ssss')
  store.commit('SET_SELECT_WAYLINE_INFO', wayline)
}

function onScroll (e: any) {
  const element = e.srcElement
  if (element.scrollTop + element.clientHeight >= element.scrollHeight - 5 && Math.ceil(body.total / body.page_size) > body.page && canRefresh.value) {
    body.page++
    getWaylines()
  }
}

interface FileItem {
  uid: string;
  name?: string;
  status?: string;
  response?: string;
  url?: string;
}

interface FileInfo {
  file: FileItem;
  fileList: FileItem[];
}
const fileList = ref<FileItem[]>([])

function beforeUpload (file: FileItem) {
  fileList.value = [file]
  loading.value = true
  return true
}

const uploadFile = async () => {
  fileList.value.forEach(async (file: FileItem) => {
    const fileData = new FormData()
    fileData.append('file', file, file.name)
    await importSubKmzFile(workspaceId, fileData).then((res) => {
      if (res.code === 0) {
        // message.success(`${file.name} 文件上传成功`)
        uploadWaylineId.value = res.data.wayline_id
        uploadWaylineName.value = res.data.name
        fileList.value = []
        canRefresh.value = true
      }
    }).finally(() => {
      loading.value = false
      fileList.value = []
      getWaylines()
    })
  })
}

function openBatchImport () {
  batchReportVisible.value = false
  batchFiles.value = []
  batchReportItems.value = []
  batchImportVisible.value = true
}

function chooseBatchFiles () {
  if (batchImportRunning.value) return
  const input = document.createElement('input')
  input.type = 'file'
  input.accept = '.kmz,application/vnd.google-earth.kmz,application/zip'
  input.multiple = true
  input.hidden = true
  const cleanup = () => input.remove()
  input.addEventListener('change', () => {
    const files = Array.from(input.files || [])
    cleanup()
    if (batchImportRunning.value || !batchImportVisible.value) return
    const selected = batchFiles.value.slice()
    const unsupported: string[] = []
    const duplicated: Array<{ uid: number; file: File; name: string }> = []
    for (const file of files) {
      if (!/\.kmz$/i.test(file.name)) {
        unsupported.push(file.name)
        continue
      }
      const existing = selected.find(item => item.name === file.name && item.file.size === file.size && item.file.lastModified === file.lastModified)
      if (existing) {
        duplicated.push(existing)
      } else {
        selected.push({ uid: ++nextBatchUid, file, name: file.name })
      }
    }
    batchFiles.value = selected
    batchReportVisible.value = false
    batchReportItems.value = []
    if (unsupported.length) {
      ElMessage.warning(`已跳过非 KMZ 文件：${unsupported.join('、')}`)
    } else if (duplicated.length) {
      ElMessage.info(`已忽略 ${duplicated.length} 份重复选择的文件，不会重复导入`)
    }
  })
  input.addEventListener('cancel', cleanup)
  document.body.appendChild(input)
  input.click()
}

function removeBatchFile (uid: number) {
  if (batchImportRunning.value) return
  batchFiles.value = batchFiles.value.filter(item => item.uid !== uid)
}

async function startBatchImport () {
  if (batchImportRunning.value) return
  const pending = batchFiles.value.slice()
  if (!pending.length) return
  const currentWorkspaceId = workspaceId
  batchImportRunning.value = true
  batchImportVisible.value = false
  batchReportVisible.value = true
  batchReportItems.value = []
  batchTotal.value = pending.length
  batchCompleted.value = 0
  batchCurrentFile.value = pending[0].name
  let imported = false
  try {
    await importKmzFiles(
      currentWorkspaceId,
      pending.map(item => item.file),
      importSubKmzFile,
      (result, completed) => {
        if (currentWorkspaceId !== workspaceId) return
        const fileItem = pending[completed - 1]
        batchReportItems.value = [...batchReportItems.value, { ...result, name: fileItem.name, uid: fileItem.uid }]
        if (result.success) batchFiles.value = batchFiles.value.filter(item => item.uid !== fileItem.uid)
        imported = imported || result.success
        batchCompleted.value = completed
        batchCurrentFile.value = pending[completed]?.name || ''
      }
    )
  } finally {
    batchImportRunning.value = false
    batchCurrentFile.value = ''
    if (imported && currentWorkspaceId === workspaceId) {
      canRefresh.value = true
      await Promise.resolve(getWaylines()).catch(() => {})
    }
  }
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

.custom-select {
  // margin-top: 10px;
  width: 300px;

  :deep(.el-select--large .el-select__wrapper) {
    min-height: 30px;
  }

  :deep(.custom-select .el-select-dropdown) {
    background-color: transparent !important;
    /* 透明背景 */
    border: 1px solid blue !important;
    /* 边框颜色 */
  }

  :deep(.custom-select .el-select-dropdown__item) {
    background-color: #05204B !important;
    /* 下拉项背景色 */
    color: #fff !important;
    /* 字体颜色 */
  }

  :deep(.el-select.is-disabled .el-select__dropdown) {
    background: #05204B;
    color: white;
  }

  :deep(.el-select__placeholder) {
    color: white;
  }

  :deep(.el-cascader-panel) {
    // box-sizing: border-box;
    // list-style: none;
    // margin: 0;
    // min-height: 100%;
    // padding: 6px 0;
    // position: relative;
    background: #05204B;
    color: white;
  }

  :deep(el-cascader__dropdown.el-popper) {
    background: #05204b !important;
    ;
    color: white;
  }
}

::v-deep .el-dialog__title {
  font-size: 16px;
  /* 修改为你想要的大小 */
  // font-weight: bold;
  color: #F1F6FF;
}

:deep(.el-dialog){
  background-color: #0B2757;
  // background: rgba(59, 116, 255, 0.15);
  // width: 25%;
  -webkit-box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
}

.okbtn {
  background-color: rgba(7, 75, 208, 1);
  // height: 40px;
  border: 1px solid rgba(0, 64, 147, 1);
}

.batch-import-hint {
  margin: 12px 0 6px;
  color: #8795a8;
  font-size: 12px;
}

.batch-import-files {
  display: flex;
  flex-wrap: wrap;
  gap: 8px;
  margin-top: 12px;
}

.batch-import-file {
  display: inline-flex;
  align-items: center;
  gap: 6px;
  padding: 4px 8px;
  border: 1px solid rgba(64, 158, 255, 0.45);
  border-radius: 4px;
  background: rgba(0, 52, 152, 0.16);
  color: #e0edff;
}

.batch-import-file button {
  padding: 0 2px;
  border: 0;
  background: transparent;
  color: inherit;
  font-size: 16px;
  line-height: 1;
  cursor: pointer;
}

.batch-import-success {
  color: #00ee8b;
}

.batch-import-failure {
  color: #ff7875;
}

.okbtn:hover {
  border: 1px solid rgba(0, 112, 209, 1);
}

.nobtn {
  background-color: rgba(255, 255, 255, 0.05);
  // height: 40px;
  border: 1px solid rgba(206, 227, 255, 0.42);
}

::v-deep .el-scrollbar__view.el-cascader-menu__list {
  background-color: #0B2756;
  // border: 1px solid #00399A;
  color: white;
  border: 1px solid #154480 !important;
  box-shadow: none;

}

::v-deep .el-popper.is-light {
  border: 1px solid #00399A;
}

.container {
  // height: 100%;
  width: 100%;
  min-width: 0;
  // padding: 10px;
  display: flex;
  flex-direction: column;
  /* 使子元素垂直排列 */
}

.ellipsis {
  white-space: nowrap;
  /* 防止换行 */
  overflow: hidden;
  /* 隐藏超出部分 */
  text-overflow: ellipsis;
  /* 显示省略号 */
}

.wayline-name {
  white-space: normal;
  overflow-wrap: anywhere;
}

.wayline-id-copy {
  font-family: monospace;
  font-size: 13px;
  padding: 0;
}

.table-container {
  min-width: 0;
  overflow: auto;
}

.main-box {
  display: flex;
  /* 使用 flexbox 布局 */
  height: calc(100vh - 80px);
  /* 设置容器高度为视口高度 */
}

.box-right {
  // background: rgba(59, 116, 255, 0.15);
  // -webkit-box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  // box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  flex: 1;
  /* 右侧占据剩余空间 */
  // width: calc(80% - 10px);
  // margin-left: 10px;
  // background-color: #2196F3; /* 蓝色背景 */
  // padding: 20px;
  /* 内边距 */
  color: white;
  /* 字体颜色 */
  // border-radius: 15px;
  // border: none;
  height: 100%;
}

// .box-right:hover {
//   box-shadow: inset 0px 0px 20px 3px rgba(34, 135, 255, 0.7);
// }
// 头部  标题 面包屑
.header {
  width: 100%;
  height: 60px;
  background: #05204B;
  padding: 16px;
  font-size: 20px;
  font-weight: bold;
  text-align: start;
  color: aliceblue;
}

// 下拉框
.select-operation {
  :deep(.el-select__placeholder) {
    color: rgba(255, 255, 255, 1);
    font-size: 14px;
    font-family: Google Sans-Medium;
    font-weight: 500;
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
  // justify-items: center; /* 这里可能是错误的，flexbox 中应该使用 justify-content */
  align-items: center;
  /* 这个会确保 label 在垂直方向居中 */
  background-color: rgba(1, 36, 98, 1);
  border-radius: 4px;
  // width: 100%;
  height: 60px;
  margin: 31px 12px 0 12px;
  padding-top: 15px;
  padding-left: 15px;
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

.content {
  margin: 15px 12px 0 12px;
  max-height: calc(100vh - 300px);
  overflow-y: auto;
}

// 操作下面的几个按钮的样式-------------------------------------------

.download,
.preview,
.temeasure,
.waylipot,
.wayliedit,
.cloud3d-edit-btn,
.bound-plan-btn {
  background-color: rgba(51, 122, 255, 0.12);
  border-radius: 4px;
  height: 28px;
  border: 1px solid rgba(0, 64, 147, 1);
  padding: 0 6px;
  margin-left: 0;
  flex: 0 0 auto;
  white-space: nowrap;
}

.download,
.preview,
.temeasure,
.waylipot,
.wayliedit {
  width: 40px;
}

.cloud3d-edit-btn,
.bound-plan-btn {
  width: 64px;
}

.delete {
  background-color: rgba(255, 92, 51, 0.19);
  border-radius: 4px;
  height: 28px;
  color: rgba(255, 215, 215, 1);
  border: 1px solid rgba(255, 132, 132, 1);
  width: 40px;
  margin-left: 0;
  flex: 0 0 auto;
}

.action-buttons .el-button {
  color: white;
  /* 使文字颜色为白色 */
}

.action-buttons {
  display: flex;
  align-items: center;
  justify-content: center;
  flex-wrap: nowrap;
  gap: 8px;
  width: 100%;
}

.action-buttons .el-button + .el-button {
  margin-left: 0;
}

.action-buttons .delete {
  color: rgba(255, 215, 215, 1);
  /* 使文字颜色为白色 */
}

//----------------------------------------------------------------------

.btn:hover {
  border: 2px solid #1299C3;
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
  // position: absolute;
  z-index: 1;
  // left: 0;
  // top: 400px;
  // margin-left: 345px;

  text-align: center;
  width: 765px;
  height: 420px;
  background: #232323;
}

.live1 {
  padding: 10px 0 0 0;
  position: absolute;
  z-index: 1;
  left: 0;
  top: 200px;
  margin-left: 345px;
  width: 940px;
  height: 690px;
  // background: #232323;
  // background: rgba(59, 116, 255, 0.2);
  background-color: #205CA1;

  // background-color: #294A72;
  // -webkit-box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  // box-shadow: inset 0px 0px 15px 1px rgba(34, 135, 255, 0.5);
  .content {
    display: flex;
    align-items: center;
    justify-content: center;
    background-color: #06346A;
    padding: 20px;

    .content-left {
      width: 300px;
      // background-color:#1d4292;
      height: 600px;
      border-right: 1px solid #023956;
    }

    .content-right {
      width: 600px;
      background-color: #1d4292;
      height: 600px;
      border: 3px dashed #3667A7;
    }

  }

}

.pagination-container {
  position: absolute;
  bottom: 40px;
  /* 距离底部的距离，可调整 */
  left: 50%;
  /* 距离右边的距离，可调整 */
  transform: translateX(-50%);
  display: flex;
  justify-content: center;
  align-items: center;
}

// 输入框
:deep(.el-input) {
  --el-input-border-color: #1d4292;
  --el-input-background-color: #1d4292;
  --el-input-text-color: white;
}

:deep(.el-input__wrapper) {
  background-color: #0B2756;
}

:deep(.el-select__wrapper) {
  background-color: #0B2756;
  box-shadow: 0 0 0 1px #163474 inset;
  color: aliceblue;
  width: 130px;
}

:deep(.el-input__inner)  {
    color: white;
}
:deep(.el-form-item__label) {
    color: white;
}

::v-deep .el-cascader-node:hover {
  background-color: #2264a7 !important;
}

::v-deep .el-cascader-node.in-active-path {
  background-color: #2264a7 !important;
}

::v-deep .el-table tr {
  background-color: #0B2756 !important;
  /* opacity: 0.6; */
  color: #F1F6FF;
  font-weight: bold;
}

::v-deep .el-select__placeholder.is-transparent {
  color: white;
}

::v-deep .el-scrollbar__view.el-select-dropdown__list {
  background-color: #0B2756;
  box-shadow: 0 0 0 1px #163474 inset;
  color: white !important;
}

::v-deep .el-select-dropdown__item.is-hovering {
  background-color: #2264a7 !important;
}

::v-deep .el-select-dropdown__item {
  color: white;
}

::v-deep .el-select__placeholder {
  color: white;
}

//============================================================================================================
// 表格 无数据内容背景设置
:deep(.el-table__empty-block) {
  background-color: #2264a7;
}

// 表格最后一条白线
:deep .el-table__inner-wrapper::before {
  height: 0;
}

/* // 修改高亮当前行颜色 */
::v-deep .el-table tbody tr:hover>td {
  background: rgba(0, 114, 245, 0.6) !important;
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

// :header-cell-style="{ height: '43px', color: 'rgba(255, 255, 255, 1)', fontSize: '16px ', fontWeight: 'bold', backgroundColor: '#00399A', borderLeft: '2px #01123288 solid', borderBottom: '1px #154480 solid' }">

/* // 斑马线颜色 */

::v-deep .el-table--striped .el-table__body tr.el-table__row--striped td {
  background: rgba(0, 45, 120, 1);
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
</style>
