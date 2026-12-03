export const sourceTextLimit = 24000

export async function extractPlanSource(file: File) {
  if (file.size > 12 * 1024 * 1024) throw new Error('资料文件不能超过 12 MiB')
  let text: string
  let truncated = false
  if (/\.pdf$/i.test(file.name)) {
    const [{ getDocument, GlobalWorkerOptions }, { default: worker }] = await Promise.all([
      import('pdfjs-dist'), import('pdfjs-dist/build/pdf.worker.min.mjs?url'),
    ])
    GlobalWorkerOptions.workerSrc = worker
    const loading = getDocument({ data: await file.arrayBuffer() })
    try {
      const pdf = await loading.promise
      const pages: string[] = []
      let length = 0
      for (let number = 1; number <= Math.min(pdf.numPages, 100); number++) {
        const page = await pdf.getPage(number)
        const content = await page.getTextContent()
        const pageText = content.items.map(item => 'str' in item ? item.str + (item.hasEOL ? '\n' : ' ') : '').join('').trim()
        if (pageText) {
          const entry = '第 ' + number + ' 页\n' + pageText
          pages.push(entry)
          length += entry.length + 2
        }
        if (length > sourceTextLimit) { truncated = true; break }
      }
      truncated ||= pdf.numPages > 100
      text = pages.join('\n\n')
    } finally { await loading.destroy() }
  } else if (/\.(txt|md)$/i.test(file.name)) {
    text = await file.text()
  } else {
    throw new Error('请选择 TXT、Markdown 或带文字层的 PDF')
  }
  if (!text.trim()) throw new Error('没有提取到文字。请选用带文字层的 PDF 或文本文件')
  return { name: file.name, text: text.slice(0, sourceTextLimit), truncated: truncated || text.length > sourceTextLimit }
}
