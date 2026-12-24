import type { Drawer, DrawerData } from '@app-types/drawer'
import { shortDate, toDay } from './timeline'

const DAY_MS = 86_400_000
const PANEL_KEY = 'ourkanban_drawers_open'

/** "04/01 to 17/01", with only one side when the other has no date. Null without dates. */
export function drawerDates(drawer: Pick<Drawer, 'startDate' | 'endDate'>): string | null {
  const start = toDay(drawer.startDate ?? undefined)
  const end = toDay(drawer.endDate ?? undefined)
  if (start !== null && end !== null) return `${shortDate(start)} to ${shortDate(end)}`
  if (start !== null) return `From ${shortDate(start)}`
  return end !== null ? `Until ${shortDate(end)}` : null
}

/** What a new drawer starts with: the next sprint, as long as the last one and right after it. */
export function nextDrawer(drawers: Drawer[]): DrawerData {
  const names = new Set(drawers.map((d) => d.name.toLowerCase()))
  let number = drawers.length + 1
  while (names.has(`sprint ${number}`)) number++
  const last = drawers.at(-1)
  const start = toDay(last?.startDate ?? undefined)
  const end = toDay(last?.endDate ?? undefined)
  const dates = start !== null && end !== null ? { startDate: isoDate(end + 1), endDate: isoDate(end + 1 + end - start) } : null
  return { name: `Sprint ${number}`, ...(dates ?? { startDate: null, endDate: null }) }
}

function isoDate(day: number): string {
  return new Date(day * DAY_MS).toISOString().slice(0, 10)
}

/** Whether the panel of drawers is open. Kept in this browser. */
export function loadDrawersOpen(): boolean {
  return localStorage.getItem(PANEL_KEY) !== 'false'
}

export function saveDrawersOpen(open: boolean) {
  localStorage.setItem(PANEL_KEY, String(open))
}
