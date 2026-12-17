import test from 'node:test'
import assert from 'node:assert/strict'
import { practiceOrder } from '../src/coach.ts'

test('a gap survives completion, a successful review retires it', () => {
  const fresh = {goalId:'a', date:'2026-01-01'}
  const reviewed = {goalId:'a', done:true, feedback:{verdict:'partial'}}
  const blocked = {goalId:'a', outcome:'blocked'}
  const items = [fresh, {}, blocked, reviewed]
  assert.deepEqual(practiceOrder(items), [reviewed, fresh, blocked])
  reviewed.feedback.verdict = 'met'
  assert.deepEqual(practiceOrder(items), [fresh, blocked])
  assert.equal(practiceOrder([blocked])[0], blocked)
})

test('prioritize recent feedback, then unfinished work and dates', () => {
  const item = (date, verdict) => ({goalId:'a', date, feedback:{date, verdict}})
  const all = [item('01'), item('02'), {...item('03'),outcome:'partial'}, item('04','partial'), item('05','insufficient')]
  assert.deepEqual(practiceOrder(all).map(s=>s.date), ['05','04','03','01','02'])
})
