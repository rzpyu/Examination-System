/** A blur and a hidden notification belong to one continuous away episode. */
export function createAwayTracker({ graceSeconds = 2, newId = () => crypto.randomUUID(), restored = null } = {}) {
  let hidden = false
  let blurred = false
  let fullscreenLost = false
  let episode = restored ? { ...restored } : null
  function dueEvent(now) {
    if (!episode || episode.queued || now - episode.startedAt < graceSeconds * 1000) return null
    episode.queued = true
    return { eventId: episode.eventId, eventType: 'SCREEN_SWITCH', hiddenSeconds: Math.max(0, Math.floor((now - episode.startedAt) / 1000)) }
  }
  return {
    update(signals, now) {
      if ('hidden' in signals) hidden = signals.hidden
      if ('blurred' in signals) blurred = signals.blurred
      if ('fullscreenLost' in signals) fullscreenLost = signals.fullscreenLost
      if (hidden || blurred || fullscreenLost) {
        if (!episode) episode = { eventId: newId(), startedAt: now, queued: false }
        return dueEvent(now)
      }
      // Background timers can be throttled: count a long episode on return too.
      const event = dueEvent(now)
      episode = null
      return event
    },
    dueEvent,
    snapshot: () => episode ? { ...episode } : null
  }
}

/** Retries read the same queued object/id until the server acknowledges it. */
export function createEventQueue(restored = []) {
  let events = []
  const push = (event) => {
    if (!event?.eventId || events.some(e => e.eventId === event.eventId && e.eventType === event.eventType)) return
    // RETURN carries the complete duration; it supersedes unsent phases of the same episode.
    if (event.eventType === 'SCREEN_RETURN') events = events.filter(e => e.eventId !== event.eventId)
    events.push({ ...event })
  }
  for (const event of restored) push(event)
  return {
    push,
    peek: () => events[0] ? { ...events[0] } : null,
    acknowledge: (id, type) => { events = events.filter(event => event.eventId !== id || (type && event.eventType !== type)) },
    snapshot: () => events.map(event => ({ ...event }))
  }
}

/** A pending local event is counted once, then replaced by the authoritative server count. */
export function projectedSwitchCount(serverCount, confirmedIds = [], localIds = []) {
  const confirmed = new Set(confirmedIds)
  return Number(serverCount || 0) + new Set(localIds.filter(id => !confirmed.has(id))).size
}

export function parseServerDate(value) {
  if (typeof value === 'number') return value
  return Date.parse(String(value || '').replace(' ', 'T'))
}

/** Both timestamps use the server's format/zone; their difference is zone independent. */
export function syncServerClock(data, localNow = Date.now()) {
  const serverNow = parseServerDate(data.serverTime)
  const deadline = parseServerDate(data.deadline)
  if (!Number.isFinite(serverNow) || !Number.isFinite(deadline)) throw new Error('服务器未返回有效截止时间')
  return { deadline, offset: serverNow - localNow }
}

export function remainingSeconds(deadline, localNow, serverOffset = 0) {
  return Math.max(0, Math.ceil((deadline - (localNow + serverOffset)) / 1000))
}

/** A rejected request remains retryable; completion is set only on acknowledgement. */
export function createSubmissionGate() {
  let inFlight = null
  let completed = false
  let result
  return {
    get busy() { return !!inFlight },
    get completed() { return completed },
    run(task) {
      if (completed) return Promise.resolve(result)
      if (inFlight) return inFlight
      inFlight = Promise.resolve().then(task).then(value => {
        result = value
        completed = true
        return value
      }).finally(() => { inFlight = null })
      return inFlight
    }
  }
}
