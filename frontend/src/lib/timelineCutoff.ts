/** From when the timeline shows tasks: the ones that ended before are left out. Kept in this browser. */
import { monthsAgo, toDay } from './timeline'

export const CUTOFF_PRESETS = [
  { id: 'today', label: 'Today' },
  { id: 'week', label: '1 week ago' },
  { id: 'month', label: '1 month ago' },
  { id: 'start', label: 'Start' },
  { id: 'custom', label: 'Custom' },
] as const
export type CutoffPreset = (typeof CUTOFF_PRESETS)[number]['id']

export const CUTOFF_UNITS = ['days', 'weeks', 'months'] as const
export type CutoffUnit = (typeof CUTOFF_UNITS)[number]
export const MAX_CUTOFF_AMOUNT = 999

export type Cutoff =
  | { kind: Exclude<CutoffPreset, 'custom'> }
  | { kind: 'custom'; amount: number; unit: CutoffUnit }
  | { kind: 'event'; eventId: string }

export const DEFAULT_CUTOFF: Cutoff = { kind: 'month' }
export const DEFAULT_CUSTOM: Cutoff = { kind: 'custom', amount: 2, unit: 'months' }

/** How many events are offered to start from. */
const NEAREST_EVENTS = 20

export interface DatedEvent {
  id: string
  title: string
  startDate: string
}

/** The first day shown, or null to show everything. */
export function cutoffDay(cutoff: Cutoff, events: DatedEvent[], now: number): number | null {
  switch (cutoff.kind) {
    case 'today':
      return now
    case 'week':
      return now - 7
    case 'month':
      return monthsAgo(now, 1)
    case 'start':
      return null
    case 'custom':
      if (cutoff.unit === 'months') return monthsAgo(now, cutoff.amount)
      return now - cutoff.amount * (cutoff.unit === 'weeks' ? 7 : 1)
    case 'event':
      return toDay(events.find((event) => event.id === cutoff.eventId)?.startDate)
  }
}

/** The saved cutoff may be an event that was deleted or is in another project. */
export function availableCutoff(cutoff: Cutoff, events: DatedEvent[]): Cutoff {
  const missing =
    cutoff.kind === 'event' && !events.some((event) => event.id === cutoff.eventId && toDay(event.startDate) !== null)
  return missing ? DEFAULT_CUTOFF : cutoff
}

/** The events closest to today, before or after it, the closest first. */
export function nearestEvents<T extends DatedEvent>(events: T[], now: number): { event: T; day: number }[] {
  return events
    .map((event) => ({ event, day: toDay(event.startDate) }))
    .filter((e): e is { event: T; day: number } => e.day !== null)
    .sort((a, b) => Math.abs(a.day - now) - Math.abs(b.day - now))
    .slice(0, NEAREST_EVENTS)
}

const STORAGE_KEY = 'ourkanban_timeline_cutoff'

export function loadCutoff(): Cutoff {
  try {
    const saved = JSON.parse(localStorage.getItem(STORAGE_KEY) ?? 'null')
    return isCutoff(saved) ? saved : DEFAULT_CUTOFF
  } catch {
    return DEFAULT_CUTOFF
  }
}

export function saveCutoff(cutoff: Cutoff) {
  localStorage.setItem(STORAGE_KEY, JSON.stringify(cutoff))
}

function isCutoff(value: Partial<Record<string, unknown>> | null): value is Cutoff {
  if (value?.kind === 'event') return typeof value.eventId === 'string'
  if (value?.kind === 'custom') return isAmount(value.amount) && CUTOFF_UNITS.some((unit) => unit === value.unit)
  return CUTOFF_PRESETS.some((preset) => preset.id === value?.kind)
}

export function isAmount(value: unknown): value is number {
  return Number.isInteger(value) && (value as number) >= 0 && (value as number) <= MAX_CUTOFF_AMOUNT
}
