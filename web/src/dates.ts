export function todayInShanghai() {
  return new Intl.DateTimeFormat('sv-SE', { timeZone: 'Asia/Shanghai' }).format(new Date())
}

export function dateAfter(origin: string, days = 0, months = 0) {
  const [year, month, day] = origin.split('-').map(Number)
  const lastDay = new Date(Date.UTC(year, month + months, 0)).getUTCDate()
  return new Date(Date.UTC(year, month - 1 + months, Math.min(day, lastDay) + days)).toISOString().slice(0, 10)
}

export function inferDeadline(idea: string, today: string): string | undefined {
  const exact = idea.match(/(20\d{2})[-年/](\d{1,2})[-月/](\d{1,2})日?/)
  if (exact) {
    const value = [exact[1], exact[2].padStart(2, '0'), exact[3].padStart(2, '0')].join('-')
    const parsed = new Date(value + 'T00:00:00Z')
    if (!Number.isNaN(parsed.getTime()) && parsed.toISOString().slice(0, 10) === value && value >= today) return value
  }
  if (/半\s*个月\s*(?:之后|以后|后|内)/.test(idea)) return dateAfter(today, 15)
  const span = idea.match(/(?:我有|只有|用|共|总共|安排|计划用)\s*(\d{1,3}|[一二两三四五六七八九十])\s*天(?!后|内|之后|以后)/)
  if (span) {
    const days = Number(span[1]) || '零一二三四五六七八九十'.indexOf(span[1].replace('两', '二'))
    if (days > 0) return dateAfter(today, days - 1)
  }
  const relative = idea.match(/(?<![0-9])([0-9]{1,3}|[一二两三四五六七八九十]+)\s*(天|周|星期|个月)\s*(之后|以后|后|内)/)
  if (relative) {
    const value = relative[1]
    const words: Record<string, number> = { 一: 1, 二: 2, 两: 2, 三: 3, 四: 4, 五: 5, 六: 6, 七: 7, 八: 8, 九: 9, 十: 10 }
    const [tens, ones] = value.split('十')
    const count = ones === undefined ? Number(value) || words[value] || 0 :
      (tens ? words[tens] || 0 : 1) * 10 + (words[ones] || 0)
    if (count) return relative[2] === '个月' ? dateAfter(today, 0, count) : dateAfter(today, count * (relative[2] === '天' ? 1 : 7))
  }
  if (/明天|明日/.test(idea)) return dateAfter(today, 1)
  if (/下周|下星期/.test(idea)) return dateAfter(today, 7)
  if (/下个月|下月/.test(idea)) return dateAfter(today, 0, 1)
}

export function splitLinks(value: string) {
  return [...new Set(value.split(/\r?\n/).map(line => line.trim()).filter(Boolean))]
}
