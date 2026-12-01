import type { RouteRecordRaw } from 'vue-router'
import type { RuntimeConfig } from '../types/runtime-config'

export interface MenuItem {
  name: string
  path: string
  label: string
  position?: 'left' | 'right'
  newWindow?: boolean
  children: MenuItem[]
  navigable: boolean
}

function isMenuHidden (route: RouteRecordRaw, config: RuntimeConfig): boolean {
  const visibility = config.menuVisibility
  if (!visibility || typeof visibility !== 'object' || Array.isArray(visibility)) return false
  if (route.meta?.showInMenu !== true || typeof route.name !== 'string' || !Object.prototype.hasOwnProperty.call(visibility, route.name)) return false
  return visibility[route.name] === false || visibility[route.name] === 0
}

// 仅真实菜单的 false/0 开关触发入口调整；未知名称和非法值不改变默认行为。
export function hasMenuRestrictions (routes: RouteRecordRaw[], config: RuntimeConfig): boolean {
  return routes.some(route => isMenuHidden(route, config) || hasMenuRestrictions(route.children || [], config))
}

// 仅筛选展示树，不修改路由记录或限制深链接。
export function getMenuTree (routes: RouteRecordRaw[], config: RuntimeConfig): MenuItem[] {
  function visit (records: RouteRecordRaw[], parentPath = '', position?: 'left' | 'right'): MenuItem[] {
    const result: MenuItem[] = []
    for (const route of records) {
      if (config.constructionOnly === true && route.meta?.hideInConstructionMode) continue
      if (isMenuHidden(route, config)) continue
      const path = route.path.startsWith('/') ? route.path : `${parentPath.replace(/\/$/, '')}/${route.path}`
      const side = route.meta?.position || position
      const children = visit(route.children || [], path, side)
      if (route.meta?.showInMenu !== true) {
        result.push(...children)
        continue
      }
      // 子项被筛空后，分组不能变为可点击的空父菜单。
      const group = (route.children || []).some(child => child.meta?.showInMenu === true)
      if (group && children.length === 0) continue
      if (!children.length && !route.component && !route.components) continue
      result.push({
        name: String(route.name || path),
        path,
        label: route.meta.label || String(route.name || ''),
        position: side,
        newWindow: route.meta.newWindow,
        children,
        navigable: !!(route.component || route.components) && !route.redirect && !/[:*]/.test(path)
      })
    }
    return result
  }
  return visit(routes)
}

export function firstMenuPath (items: MenuItem[]): string | undefined {
  for (const item of items) {
    const path = item.children.length ? firstMenuPath(item.children) : item.navigable ? item.path : undefined
    if (path) return path
  }
}

export function findMenuIndexByPath (items: MenuItem[], path: string, prefix = ''): string | undefined {
  for (let i = 0; i < items.length; i++) {
    const index = `${prefix}${i + 1}`
    if (items[i].path === path) return index
    const child = findMenuIndexByPath(items[i].children, path, `${index}-`)
    if (child) return child
  }
}

// 仅有效关闭开关会调整默认入口；全关时停留在 workspace 展示提示，不拦截深链接。
export function workspaceMenuLanding (routes: RouteRecordRaw[], config: RuntimeConfig, legacyPath: string): string | undefined {
  if (!hasMenuRestrictions(routes, config)) return legacyPath
  const tree = getMenuTree(routes, config)
  function containsLanding (items: MenuItem[]): boolean {
    return items.some(item => item.children.length ? containsLanding(item.children) : item.navigable && item.path === legacyPath)
  }
  return containsLanding(tree) ? legacyPath : firstMenuPath(tree)
}
