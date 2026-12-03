import test from 'node:test'
import assert from 'node:assert/strict'
import { createAwayTracker, createEventQueue, syncServerClock, remainingSeconds, createSubmissionGate, projectedSwitchCount } from '../src/utils/examSession.js'

test('blur + visibilitychange count once, a new leave after full recovery counts again', () => {
  let id = 0
  const tracker = createAwayTracker({ graceSeconds: 2, newId: () => `event-${++id}` })
  assert.equal(tracker.update({ blurred: true }, 0), null)
  assert.equal(tracker.update({ hidden: true }, 30), null)
  assert.deepEqual(tracker.dueEvent(2000), { eventId: 'event-1', eventType: 'SCREEN_SWITCH', hiddenSeconds: 2 })
  assert.equal(tracker.dueEvent(8000), null)
  assert.equal(tracker.update({ blurred: false }, 9000), null)
  assert.equal(tracker.update({ hidden: false }, 9010), null)
  assert.equal(tracker.update({ blurred: true }, 10000), null)
  assert.equal(tracker.dueEvent(12000).eventId, 'event-2')
})

test('short leave is ignored and throttled background timers count on return', () => {
  const tracker = createAwayTracker({ graceSeconds: 2, newId: () => 'stable-id' })
  tracker.update({ hidden: true }, 0)
  assert.equal(tracker.update({ hidden: false }, 1500), null)
  tracker.update({ blurred: true }, 2000)
  assert.equal(tracker.update({ blurred: false }, 9000).hiddenSeconds, 7)
  assert.equal(tracker.dueEvent(20000), null)
})

test('offline queue survives JSON persistence and retries retain eventId without duplication', () => {
  const queue = createEventQueue()
  const event = { eventId: 'offline-episode', eventType: 'SCREEN_SWITCH', hiddenSeconds: 3 }
  queue.push(event)
  queue.push(event)
  assert.equal(queue.snapshot().length, 1)
  const retryQueue = createEventQueue(JSON.parse(JSON.stringify(queue.snapshot())))
  assert.deepEqual(retryQueue.peek(), event)
  assert.deepEqual(retryQueue.peek(), event) // network rejection: no acknowledgement
  retryQueue.acknowledge('other-id')
  assert.equal(retryQueue.peek().eventId, event.eventId)
  retryQueue.acknowledge(event.eventId)
  assert.equal(retryQueue.peek(), null)
})

test('restored active episode preserves identity across reload', () => {
  const tracker = createAwayTracker({ graceSeconds: 1, newId: () => 'original' })
  tracker.update({ blurred: true }, 1000)
  const restored = createAwayTracker({ graceSeconds: 1, restored: tracker.snapshot(), newId: () => 'wrong' })
  assert.equal(restored.update({ blurred: false, hidden: false }, 4000).eventId, 'original')
})

test('countdown uses absolute server deadline after background time jumps and clock skew', () => {
  const clock = syncServerClock({ serverTime: '2026-11-18T14:00:00Z', deadline: '2026-11-18T14:05:00Z' }, 10000)
  assert.equal(remainingSeconds(clock.deadline, 10000, clock.offset), 300)
  assert.equal(remainingSeconds(clock.deadline, 190000, clock.offset), 120)
  assert.equal(remainingSeconds(clock.deadline, 410000, clock.offset), 0)
  assert.throws(() => syncServerClock({ deadline: 'invalid' }), /截止时间/)
})

test('failed submit never marks success; retry succeeds and concurrent requests share one task', async () => {
  const gate = createSubmissionGate()
  await assert.rejects(gate.run(async () => { throw new Error('offline') }), /offline/)
  assert.equal(gate.completed, false)
  assert.equal(gate.busy, false)
  let acknowledge
  let count = 0
  const first = gate.run(() => { count++; return new Promise(resolve => { acknowledge = resolve }) })
  const second = gate.run(() => { throw new Error('duplicate request') })
  assert.equal(first, second)
  await Promise.resolve()
  assert.equal(count, 1)
  assert.equal(gate.completed, false)
  acknowledge('server-confirmed')
  assert.equal(await first, 'server-confirmed')
  assert.equal(gate.completed, true)
  assert.equal(await gate.run(() => { throw new Error('already completed') }), 'server-confirmed')
})


test('leave threshold and return share one episode but have independent queue acknowledgements', () => {
  const q = createEventQueue()
  q.push({eventId:'one',eventType:'SCREEN_LEAVE',hiddenSeconds:0})
  q.push({eventId:'one',eventType:'SCREEN_SWITCH',hiddenSeconds:2})
  q.acknowledge('one','SCREEN_LEAVE')
  assert.equal(q.peek().eventType,'SCREEN_SWITCH')
  q.push({eventId:'one',eventType:'SCREEN_RETURN',hiddenSeconds:5})
  q.acknowledge('one','SCREEN_SWITCH')
  assert.equal(q.peek().eventType,'SCREEN_RETURN')
  q.acknowledge('one','SCREEN_RETURN')
  assert.equal(q.peek(),null)
})

test('return supersedes unsent phases without losing other episodes or creating duplicates', () => {
  const q = createEventQueue([{eventId:'a',eventType:'SCREEN_LEAVE'},{eventId:'b',eventType:'SCREEN_LEAVE'}])
  q.push({eventId:'a',eventType:'SCREEN_RETURN',hiddenSeconds:1})
  q.push({eventId:'a',eventType:'SCREEN_RETURN',hiddenSeconds:1})
  assert.equal(q.snapshot().length,2)
  assert.equal(q.snapshot().find(e=>e.eventId==='a').eventType,'SCREEN_RETURN')
})

test('immediate pending display converges to the server count without double counting', () => {
  assert.equal(projectedSwitchCount(0,[],['a','a']),1)
  assert.equal(projectedSwitchCount(1,['a'],['a']),1)
  assert.equal(projectedSwitchCount(1,['a'],['a','b']),2)
  assert.equal(projectedSwitchCount(2,['a','b'],['a','b']),2)
})


test('zero grace reports the first blur in the same call without a timer', () => {
  const tracker=createAwayTracker({graceSeconds:0,newId:()=> 'immediate'})
  assert.deepEqual(tracker.update({blurred:true},1000),{eventId:'immediate',eventType:'SCREEN_SWITCH',hiddenSeconds:0})
  assert.equal(tracker.update({hidden:true},1001),null)
})


test('fullscreen exit and blur share one warning until fullscreen and focus both recover', () => {
  let n=0;const t=createAwayTracker({graceSeconds:0,newId:()=>String(++n)})
  assert.equal(t.update({fullscreenLost:true},0).eventId,'1')
  assert.equal(t.update({blurred:true,hidden:true},1),null)
  t.update({blurred:false,hidden:false},2)
  assert.equal(t.snapshot().eventId,'1')
  t.update({fullscreenLost:false},3)
  assert.equal(t.snapshot(),null)
  assert.equal(t.update({blurred:true},4).eventId,'2')
})
