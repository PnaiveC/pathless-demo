const fs = require('node:fs')
const path = require('node:path')
const katex = require('katex')

function escapeHtml(text) {
  return text.replaceAll('&', '&amp;').replaceAll('<', '&lt;').replaceAll('>', '&gt;').replaceAll('"', '&quot;')
}

function mathText(text) {
  const expression = /\$\$([\s\S]+?)\$\$|\$([^$\n]+)\$/g
  let html = ''
  let offset = 0
  for (const match of text.matchAll(expression)) {
    html += escapeHtml(text.slice(offset, match.index))
    html += katex.renderToString(match[1] ?? match[2], {
      displayMode: match[1] !== undefined, trust: false, throwOnError: false,
      strict: 'ignore', maxExpand: 500, maxSize: 25,
    })
    offset = match.index + match[0].length
  }
  return html + escapeHtml(text.slice(offset))
}

function text(value, max) {
  if (typeof value !== 'string' || !value.trim() || value.length > max) throw new Error('练习单内容无效')
  return value
}

let mathStyle
function stylesheet() {
  if (mathStyle) return mathStyle
  const stylesheet = require.resolve('katex/dist/katex.min.css')
  const css = fs.readFileSync(stylesheet, 'utf8')
  mathStyle = css.replace(/url\((fonts\/[^)]+\.woff2)\)[^}]*?(?=})/g, (_, font) =>
    'url(data:font/woff2;base64,' + fs.readFileSync(path.join(path.dirname(stylesheet), font)).toString('base64') + ') format("woff2")')
  return mathStyle
}

function worksheetHtml(input) {
  const title = escapeHtml(text(input?.title, 100))
  if (!Array.isArray(input.problems) || input.problems.length < 3 || input.problems.length > 6) {
    throw new Error('练习单需要 3 至 6 道题')
  }
  const questions = []
  const solutions = []
  for (const [index, problem] of input.problems.entries()) {
    questions.push('<article><h2>第 ' + (index + 1) + ' 题</h2><div class="copy">' +
      mathText(text(problem.question, 1600)) + '</div><div class="lines" aria-label="作答空间"><i></i><i></i><i></i><i></i></div></article>')
    solutions.push('<article><h2>第 ' + (index + 1) + ' 题</h2><div class="copy">' +
      mathText(text(problem.solution, 2200)) + '</div></article>')
  }
  return `<!doctype html><html lang="zh-CN"><head><meta charset="utf-8">
    <meta http-equiv="Content-Security-Policy" content="default-src 'none'; style-src 'unsafe-inline'; font-src data:">
    <title>${title}</title><style>${stylesheet()}
    @page { size: A4; margin: 17mm 19mm; }
    body { font: 11pt/1.55 "Microsoft YaHei", "Noto Sans CJK SC", sans-serif; color: #171717; margin: 0; }
    h1 { font-size: 22pt; line-height: 1.25; margin: 0 0 2mm; }
    header { border-bottom: 1px solid #333; padding-bottom: 4mm; margin-bottom: 5mm; }
    header p { margin: 0; color: #444; }
    h2 { font-size: 12pt; margin: 0 0 2mm; break-after: avoid; }
    article { break-inside: avoid; margin-bottom: 6mm; }
    .copy { white-space: pre-wrap; overflow-wrap: anywhere; }
    .katex { white-space: normal; }
    .lines { break-inside: avoid; }
    .lines i { display: block; height: 8mm; border-bottom: 1px solid #c9c9c9; }
    .solutions { break-before: page; }
    </style></head><body>
    <header><h1>${title}</h1><p>AI 生成 · 练习题</p></header>${questions.join('')}
    <section class="solutions"><header><h1>答案与解析</h1><p>${title} · AI 生成</p></header>${solutions.join('')}</section>
    </body></html>`
}

async function printWorksheet(BrowserWindow, html) {
  const preview = new BrowserWindow({ show: false, webPreferences: { sandbox: true, contextIsolation: true, nodeIntegration: false } })
  try {
    await preview.loadURL('data:text/html;charset=utf-8,' + encodeURIComponent(html))
    await preview.webContents.executeJavaScript('document.fonts.ready.then(() => true)')
    return await preview.webContents.printToPDF({ preferCSSPageSize: true })
  } finally { preview.destroy() }
}

module.exports = { worksheetHtml, printWorksheet }
