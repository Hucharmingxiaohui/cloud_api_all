import type { IWorkspaceResponse } from '/@/api/http/type'

export interface KmzImportResult {
  name: string
  success: boolean
  message: string
}

type ImportKmz = (workspaceId: string, form: FormData) => Promise<IWorkspaceResponse<any>>

export async function importKmzFiles (
  workspaceId: string,
  files: File[],
  importFile: ImportKmz,
  onResult: (result: KmzImportResult, completed: number, total: number) => void
): Promise<KmzImportResult[]> {
  const results: KmzImportResult[] = []
  for (const file of files) {
    let result: KmzImportResult
    try {
      if (!/\.kmz$/i.test(file.name)) throw new Error('请选择 KMZ 文件')
      const form = new FormData()
      form.append('file', file, file.name)
      const res = await importFile(workspaceId, form)
      if (res?.code !== 0 || !res.data?.wayline_id || typeof res.data.name !== 'string' || !res.data.name.trim()) {
        throw new Error(res?.message || '导入接口未返回有效航线')
      }
      result = { name: file.name, success: true, message: '导入成功' }
    } catch (error: unknown) {
      const failure = error as { message?: string; response?: { data?: { message?: string } } } | null
      const message = failure?.response?.data?.message || failure?.message || '导入失败'
      result = { name: file.name, success: false, message }
    }
    results.push(result)
    onResult(result, results.length, files.length)
  }
  return results
}
