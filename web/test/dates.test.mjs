import assert from 'node:assert/strict'
import test from 'node:test'
import { inferDeadline } from '../src/dates.ts'

test('includes today when counting available study days', () => {
  assert.equal(inferDeadline('我有两天，每天25分钟', '2026-12-31'), '2027-01-01')
  assert.equal(inferDeadline('只有一天', '2026-12-17'), '2026-12-17')
  assert.equal(inferDeadline('两天后', '2026-12-17'), '2026-12-19')
})

test('interprets Chinese durations with tens and half a month', () => {
  assert.equal(inferDeadline('十五天内做完', '2026-12-03'), '2026-12-18')
  assert.equal(inferDeadline('二十一天后复习', '2026-12-03'), '2026-12-24')
  assert.equal(inferDeadline('半个月内做完', '2026-12-03'), '2026-12-18')
})

test('keeps valid explicit dates and clamps month-end durations', () => {
  assert.equal(inferDeadline('在 2027年2月28日前做完', '2026-12-03'), '2027-02-28')
  assert.equal(inferDeadline('在 2027年2月30日前做完', '2026-12-03'), undefined)
  assert.equal(inferDeadline('一个月后复习', '2027-01-31'), '2027-02-28')
})
