/**
 * 工具函数，路径拼接
 */
export function getImageUrl (baseURL, path) {
  if (!path) return ''
  if (!baseURL) return ''

  const lastPath = path.replace(/^\/+/, '') // 移除开头的斜杠

  // 确保baseURL以斜杠结尾，路径不以斜杠开头
  if (baseURL.endsWith('/')) {
    return baseURL + lastPath
  } else {
    return baseURL + '/' + lastPath
  }
}

export function getMapTileUrl (mapTileURL, z, x, y) {
  const path = `${z}/${x}/${y}.png`
  const base = typeof mapTileURL === 'string' ? mapTileURL.trim() : ''
  if (!base) return `/api/${path}`
  if (base.includes('{z}') || base.includes('{x}') || base.includes('{y}')) {
    return [z, x, y].every((v, i) => Number.isSafeInteger(v) && v >= 0)
      ? base.replace(/\{([zxy])\}/g, (_, key) => ({ z, x, y })[key])
      : ''
  }
  return getImageUrl(base, path)
}

export function createMapTileLayerOptions (mapTileURL, enabled = true) {
  if (!enabled) return { tileUrl: '' }
  return {
    getTileUrl: (x, y, z) => getMapTileUrl(mapTileURL, z, x, y),
    opacity: 1,
    zIndex: 99
  }
}
