import { ElMessage } from 'element-plus'
import request, { CommonListResponse, IPage, IWorkspaceResponse } from '/@/api/http/request'
const HTTP_PREFIX = '/media/api/v1'
const HTTP_PREFIX_TWO = '/fjReport/api/v1'

export async function syncOrdinaryImagesApi (jobId: string): Promise<IWorkspaceResponse<{}>> {
  const result = await request.post(`${HTTP_PREFIX_TWO}/syncOrdinaryImages`, { jobId }, { timeout: 300000 })
  return result.data
}

// Get Media Files
export const getMediaFiles = async function (wid: string, pagination: IPage): Promise<IWorkspaceResponse<any>> {
  const url = `${HTTP_PREFIX}/files/${wid}/files?page=${pagination.page}&page_size=${pagination.page_size}`
  const result = await request.get(url)
  return result.data
}
// Download Media File
export const downloadMediaFile = async function (workspaceId: string, fileId: string): Promise<any> {
  const url = `${HTTP_PREFIX}/files/${workspaceId}/file/${fileId}/url`
  const result = await request.get(url, { responseType: 'blob' })
  if (result.data.type === 'application/json') {
    const reader = new FileReader()
    reader.onload = function (e) {
      const text = reader.result as string
      const result = JSON.parse(text)
      ElMessage.error(result.message)
    }
    reader.readAsText(result.data, 'utf-8')
    console.log('json')
  } else {
    console.log('nojson')
    return result.data
  }
}

export const downloadThumbnail = async function (workspaceId: string, fileId: string): Promise<any> {
  const url = `${HTTP_PREFIX}/files/${workspaceId}/file/${fileId}/getthumbnail`
  const result = await request.get(url, { responseType: 'blob' })
  if (result.data.type === 'application/json') {
    const reader = new FileReader()
    reader.onload = function (e) {
      const text = reader.result as string
      const result = JSON.parse(text)
      ElMessage.error(result.message)
    }
    reader.readAsText(result.data, 'utf-8')
    console.log('json')
  } else {
    console.log('nojson')
    return result.data
  }
}

// 模糊查询当前图片
export const getOneImage = async function (wid:string, fileName:string, pagination: IPage) : Promise<CommonListResponse<any>> {
  const url = `${HTTP_PREFIX}/files/${wid}/files/${fileName}?page=${pagination.page}&page_size=${pagination.page_size}`
  const result = await request.get(url)
  return result.data
}

// 删除媒体
export const deleteOneImage = async function (wid:string, fileId: string) : Promise<CommonListResponse<any>> {
  const url = `${HTTP_PREFIX}/files/${wid}/files/${fileId}`
  const result = await request.delete(url)
  return result.data
}

// 根据任务id和航线id查询结果
export async function getTaskResultById (job_id: string, workspace_id:string, wayline_id:string): Promise<IWorkspaceResponse<{}>> {
  const url = `${HTTP_PREFIX}/files/getMediaDileByJobId?job_id=${job_id}&workspace_id=${workspace_id}&wayline_id=${wayline_id}`
  const result = await request.get(url)
  return result.data
}

// 根据任务id和航线id查询结果飞行结果 改
export async function getFlyTaskResultApi (data): Promise<IWorkspaceResponse<{}>> {
  const url = `${HTTP_PREFIX}/files/getMediaFileByJobId?job_id=${data.job_id}&workspace_id=${data.workspace_id}&page=${data.page}&pageSize=${data.pageSize}&fileName=${data.name}`
  const result = await request.get(url)
  return result.data
}

/**
 *生成任务结果报告
 *
 */
// 生成报告
export async function createFlyTaskReportApi (data): Promise<IWorkspaceResponse<{}>> {
  const url = `${HTTP_PREFIX_TWO}/createTaskReport`
  const result = await request.post(url, data)
  return result.data
}

// 下载报告
export const downloadFlyTaskReportApi = async function (jobId: string): Promise<any> {
  const url = `${HTTP_PREFIX_TWO}/download?jobId=${jobId}`
  const result = await request.get(url, { responseType: 'blob' })
  if (result.data.type === 'application/json') {
    const reader = new FileReader()
    reader.onload = function (e) {
      const text = reader.result as string
      const result = JSON.parse(text)
      ElMessage.error(result.message)
    }
    reader.readAsText(result.data, 'utf-8')
    console.log('json')
  } else {
    console.log('nojson')
    return result.data
  }
}

// 删除报告
export async function previewCollectionReportApi (jobId: string): Promise<string> {
  const result = await request.get(`${HTTP_PREFIX_TWO}/collectionReportPreview?jobId=${encodeURIComponent(jobId)}`, { responseType: 'text' })
  if (typeof result.data !== 'string' || !result.data.startsWith('<!doctype html>')) throw new Error('报告预览失败，请重新生成')
  return result.data
}

export async function deleteFlyTaskReportApi (job_id: string): Promise<IWorkspaceResponse<{}>> {
  const url = `${HTTP_PREFIX_TWO}/deleteReport?jobId=${job_id}`
  const result = await request.get(url)
  return result.data
}

// 多航线计划：生成本次执行批次的完整报告
export async function createPlanRunReportApi (runId: string): Promise<IWorkspaceResponse<{}>> {
  const url = `${HTTP_PREFIX_TWO}/createPlanRunReport`
  const result = await request.post(url, { runId })
  return result.data
}

// 多航线计划：查询完整报告生成状态，GENERATING / SUCCESS / FAILED，空串表示尚未生成
export async function getPlanRunReportStatusApi (runId: string): Promise<IWorkspaceResponse<any>> {
  const url = `${HTTP_PREFIX_TWO}/planRunReportStatus?runId=${encodeURIComponent(runId)}`
  const result = await request.get(url)
  return result.data
}

// 多航线计划：下载本次执行批次的完整报告
export const downloadPlanRunReportApi = async function (runId: string): Promise<any> {
  const url = `${HTTP_PREFIX_TWO}/downloadPlanRunReport?runId=${encodeURIComponent(runId)}`
  const result = await request.get(url, { responseType: 'blob' })
  return result.data
}

// 下载结果数据集
export const downloadImageZipApi = async function (jobId: string): Promise<any> {
  const url = `${HTTP_PREFIX_TWO}/download-folder?jobId=${jobId}`
  const result = await request.get(url, { responseType: 'blob' })
  if (result.data.type === 'application/json') {
    const reader = new FileReader()
    reader.onload = function (e) {
      const text = reader.result as string
      const result = JSON.parse(text)
      ElMessage.error(result.message)
    }
    reader.readAsText(result.data, 'utf-8')
    console.log('json')
  } else {
    console.log('nojson')
    return result.data
  }
}

// 下载所有原始图片
export const downloadOriginImageZipApi = async function (jobId: string): Promise<any> {
  const url = `${HTTP_PREFIX_TWO}/exportPic?jobId=${jobId}`
  const result = await request.get(url, { responseType: 'blob' })
  if (result.data.type === 'application/json') {
    const reader = new FileReader()
    reader.onload = function (e) {
      const text = reader.result as string
      const result = JSON.parse(text)
      ElMessage.error(result.message)
    }
    reader.readAsText(result.data, 'utf-8')
    console.log('json')
  } else {
    console.log('nojson')
    return result.data
  }
}

// 导入标注图片
export const importLabelImageApi = async function (file: {}): Promise<IWorkspaceResponse<any>> {
  const url = '/fjReport/api/v1/batch/upload'
  const result = await request.post(url, file, {
    headers: {
      'Content-Type': 'multipart/form-data',
    }
  })
  return result.data
}

// 手动分析

// 获取任务结果显示类型,决定显示内容
export async function getTaskResultTypeApi (job_id: string): Promise<IWorkspaceResponse<{}>> {
  const url = `${HTTP_PREFIX}/files/getPlanType?job_id=${job_id}`
  const result = await request.get(url)
  return result.data
}

// 测试接口   根据worckspaceId 和fileId生成缩略图
export async function getThumbnailById (file_id: string, workspace_id:string): Promise<IWorkspaceResponse<{}>> {
  const url = `${HTTP_PREFIX}/files/getThumbnailByJobId?file_id=${file_id}&workspace_id=${workspace_id}`
  const result = await request.get(url)
  return result.data
}
