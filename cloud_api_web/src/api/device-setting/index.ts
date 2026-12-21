import request, { IWorkspaceResponse } from '/@/api/http/request'
import { ELocalStorageKey } from '/@/types'
import { NightLightsStateEnum, DistanceLimitStatus, ObstacleAvoidance } from '/@/types/device-setting'

const MNG_API_PREFIX = '/manage/api/v1'
const workspaceId: string = localStorage.getItem(ELocalStorageKey.WorkspaceId) || ''

export interface PutDevicePropsBody {
  night_lights_state?: NightLightsStateEnum;// 夜航灯开关
  height_limit?: number;// 限高设置
  distance_limit_status?: DistanceLimitStatus;// 限远开关
  obstacle_avoidance?: ObstacleAvoidance;// 飞行器避障开关设置
}

// 无人机未开机时按数据库记录与机型获取红外相机完整 payload_index
//  /manage/api/v1/devices/{{workspace_id}}/devices/{{device_sn}}/payloads
export async function getDevicePayloadIndexes (workspaceId: string, deviceSn: string): Promise<IWorkspaceResponse<string>> {
  const resp = await request.get(`${MNG_API_PREFIX}/devices/${workspaceId}/devices/${deviceSn}/payloads`)
  return resp.data
}

export interface ThermalPaletteBody {
  thermal_current_palette_style: {
    payload_index: string
    thermal_current_palette_style: number
  }
}

/**
 * 设置设备属性
 * @param params
 * @returns
 */
//  /manage/api/v1/devices/{{workspace_id}}/devices/{{device_sn}}/property
export async function putDeviceProps (deviceSn: string, body: PutDevicePropsBody): Promise<IWorkspaceResponse<{}>> {
  const resp = await request.put(`${MNG_API_PREFIX}/devices/${workspaceId}/devices/${deviceSn}/property`, body)
  return resp.data
}

// 航线下发前应用无人机未开机时预置的红外调色盘
//  /wayline/api/v1/workspaces/{{workspace_id}}/docks/{{dock_sn}}/thermal-palette/apply
export async function applyThermalPalette (workspaceId: string, dockSn: string): Promise<IWorkspaceResponse<{}>> {
  const resp = await request.post(`/wayline/api/v1/workspaces/${workspaceId}/docks/${dockSn}/thermal-palette/apply`)
  return resp.data
}

export async function setThermalPalette (workspaceId: string, deviceSn: string, body: ThermalPaletteBody): Promise<IWorkspaceResponse<{}>> {
  const resp = await request.put(`${MNG_API_PREFIX}/devices/${workspaceId}/devices/${deviceSn}/property`, body)
  return resp.data
}

// 读取红外相机最近一次设置的调色盘样式（无人机未开机时展示当前铁红开关状态）
//  /manage/api/v1/devices/{{workspace_id}}/devices/{{device_sn}}/thermal-palette?payload_index=xx-x-x
export async function getThermalPaletteStyle (workspaceId: string, deviceSn: string, payloadIndex: string): Promise<IWorkspaceResponse<number | null>> {
  const resp = await request.get(`${MNG_API_PREFIX}/devices/${workspaceId}/devices/${deviceSn}/thermal-palette?payload_index=${encodeURIComponent(payloadIndex)}`)
  return resp.data
}
