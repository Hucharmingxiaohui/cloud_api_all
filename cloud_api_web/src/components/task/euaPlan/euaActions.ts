import { EuaBatchResult } from '/@/api/cq-eua-plan'

export function actionError (error: any, fallback: string): string {
  return error?.response?.data?.message || error?.response?.data?.msg || error?.message || error?.msg || fallback
}

export function batchDeleteSucceeded (result: EuaBatchResult | undefined, expected: number): boolean {
  const data = result as any
  const succeeded = data?.succeededIds ?? data?.succeeded_ids
  return Array.isArray(succeeded) && succeeded.length === expected && Array.isArray(data?.failures) && data.failures.length === 0
}
