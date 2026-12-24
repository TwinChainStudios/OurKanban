/** Dates and preferences of the timeline view. Days are whole numbers, so they can be subtracted. */

const DAY_MS = 86_400_000
const MONTHS = ['Jan', 'Feb', 'Mar', 'Apr', 'May', 'Jun', 'Jul', 'Aug', 'Sep', 'Oct', 'Nov', 'Dec']

/** Dates further than this from today don't stretch the timeline, so a mistyped year can't break it. */
const MAX_DAYS_FROM_TODAY = 730
const MARGIN_DAYS = 10

/** "2026-12-23" as a day number, or null when there is no valid date. */
export function toDay(date: string | undefined): number | null {
  const [y, m, d] = (date ?? '').slice(0, 10).split('-').map(Number)
  return y && m && d ? Date.UTC(y, m - 1, d) / DAY_MS : null
}

export function today(): number {
  const now = new Date()
  return Date.UTC(now.getFullYear(), now.getMonth(), now.getDate()) / DAY_MS
}

/** The same day of an earlier month, or its last day when it is shorter. */
export function monthsAgo(day: number, amount: number): number {
  const date = new Date(day * DAY_MS)
  const year = date.getUTCFullYear()
  const month = date.getUTCMonth() - amount
  const lastOfMonth = new Date(Date.UTC(year, month + 1, 0)).getUTCDate()
  return Date.UTC(year, month, Math.min(date.getUTCDate(), lastOfMonth)) / DAY_MS
}

/** First and last day of a task. With only one date it lasts that day; without any it is null. */
export function taskSpan(task: { startDate: string; endDate: string }): { start: number; end: number } | null {
  const start = toDay(task.startDate) ?? toDay(task.endDate)
  const end = toDay(task.endDate) ?? start
  if (start === null || end === null) return null
  return { start: Math.min(start, end), end: Math.max(start, end) }
}

/** The days to draw, at least `minDays`: every given one and today, with some room around, from a Monday to a Sunday. */
export function timelineRange(days: number[], now: number, minDays: number): { start: number; end: number } {
  const near = days.filter((day) => Math.abs(day - now) <= MAX_DAYS_FROM_TODAY)
  const first = near.reduce((a, b) => Math.min(a, b), now) - MARGIN_DAYS
  const last = Math.max(near.reduce((a, b) => Math.max(a, b), now) + MARGIN_DAYS, first + minDays)
  return { start: first - weekday(first), end: last + 6 - weekday(last) }
}

/** 0 is Monday. Day 0 (1 January 1970) was a Thursday. */
function weekday(day: number): number {
  return (((day + 3) % 7) + 7) % 7
}

export function mondays(start: number, end: number): number[] {
  const days: number[] = []
  for (let day = start + ((7 - weekday(start)) % 7); day <= end; day += 7) days.push(day)
  return days
}

/** The months between two days, each with the part of it that is in between. */
export function months(start: number, end: number): { start: number; end: number; label: string }[] {
  const list = []
  for (let day = start; day <= end; ) {
    const date = new Date(day * DAY_MS)
    const next = Date.UTC(date.getUTCFullYear(), date.getUTCMonth() + 1, 1) / DAY_MS
    list.push({
      start: day,
      end: Math.min(next - 1, end),
      label: `${MONTHS[date.getUTCMonth()]} ${date.getUTCFullYear()}`,
    })
    day = next
  }
  return list
}

/** "23/12" */
export function shortDate(day: number): string {
  const date = new Date(day * DAY_MS)
  return `${String(date.getUTCDate()).padStart(2, '0')}/${String(date.getUTCMonth() + 1).padStart(2, '0')}`
}

export const GROUPINGS = [
  { id: 'person', label: 'Person' },
  { id: 'objective', label: 'Objective' },
  { id: 'progress', label: 'Progress' },
  { id: 'drawer', label: 'Drawer' },
  { id: 'priority', label: 'Priority' },
] as const
/** For timelines that mix several projects. */
export const PERSONAL_GROUPINGS = [{ id: 'project', label: 'Project' }, ...GROUPINGS] as const
export type Grouping = (typeof PERSONAL_GROUPINGS)[number]['id']

/** Width of a day in pixels. */
export const ZOOMS = [
  { id: 'day', label: 'Day', dayWidth: 40 },
  { id: 'week', label: 'Week', dayWidth: 16 },
  { id: 'month', label: 'Month', dayWidth: 6 },
] as const
export type Zoom = (typeof ZOOMS)[number]['id']

const GROUPING_KEY = 'ourkanban_timeline_grouping'
const PERSONAL_GROUPING_KEY = 'ourkanban_personal_timeline_grouping'
const ZOOM_KEY = 'ourkanban_timeline_zoom'

export function loadGrouping(personal: boolean): Grouping {
  const saved = localStorage.getItem(personal ? PERSONAL_GROUPING_KEY : GROUPING_KEY)
  return personal
    ? (PERSONAL_GROUPINGS.find((g) => g.id === saved)?.id ?? 'project')
    : (GROUPINGS.find((g) => g.id === saved)?.id ?? 'person')
}

export function saveGrouping(grouping: Grouping, personal: boolean) {
  localStorage.setItem(personal ? PERSONAL_GROUPING_KEY : GROUPING_KEY, grouping)
}

export function loadZoom(): Zoom {
  const saved = localStorage.getItem(ZOOM_KEY)
  return ZOOMS.find((z) => z.id === saved)?.id ?? 'week'
}

export function saveZoom(zoom: Zoom) {
  localStorage.setItem(ZOOM_KEY, zoom)
}
