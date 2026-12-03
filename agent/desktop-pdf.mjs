import { getDocument, GlobalWorkerOptions } from './pdf.mjs'

GlobalWorkerOptions.workerSrc = new URL('./pdf.worker.mjs', import.meta.url).href

export function openPdf(base64) {
  const data = Uint8Array.fromBase64(base64)
  return getDocument({ data, useWasm: false, useWorkerFetch: false, isEvalSupported: false })
}
