export interface CloudRendererAlignParams {
  alignSplatFile: string
  alignReferenceTileset: string
}

export interface CloudRendererIceServer {
  urls: string
  username?: string
  credential?: string
}

export interface CloudRendererConfig {
  enabled: boolean
  baseURL: string
  renderer?: 'outdoor' | 'align' | 'wayline'
  pointCloudFile: string
  rendererParams: CloudRendererAlignParams
  iceServers: CloudRendererIceServer[]
}

export interface FlightAirspaceConfig {
  enabled: boolean
  name: string
  heightLabel: string
  coordinateSystem: 'WGS84'
  points: number[][]
}

export interface RuntimeConfig {
  /** 菜单 route name 开关：true/1 显示，false/0 隐藏整分支；未列出默认显示，不作为访问权限 */
  menuVisibility?: Record<string, boolean | 0 | 1>
  terrainElevation?: { enabled: boolean; url: string }
  flightAirspace?: FlightAirspaceConfig
  /** 工地巡检部署隐藏其他专业菜单；默认关闭，仅布尔 true 开启 */
  constructionOnly?: boolean
  baseURL?: string
  /** 可选地图瓦片地址；缺省沿用同源 /api/{z}/{x}/{y}.png */
  mapTileURL?: string
  kmzURL?: string
  websocketURL?: string
  rtmpURL?: string
  rtcURL?: string
  flvURL?: string
  UEPixURL?: string
  cloudRenderer?: Partial<CloudRendererConfig>
  [key: string]: unknown
}
