import { CalendarDays, ChartGantt, Layout, LayoutGrid } from 'lucide-react'

/** The views of a project, in the order of their tabs. */
export const BOARD_VIEWS = [
  { id: 'kanban', label: 'Board', icon: Layout },
  { id: 'calendar', label: 'Calendar', icon: CalendarDays },
  { id: 'timeline', label: 'Timeline', icon: ChartGantt },
  { id: 'blackboard', label: 'Blackboard', icon: LayoutGrid },
] as const

export type BoardViewInfo = (typeof BOARD_VIEWS)[number]
export type BoardView = BoardViewInfo['id']

/** The views of the personal space. Blackboards belong to a single project. */
export const PERSONAL_VIEWS = BOARD_VIEWS.filter((view) => view.id !== 'blackboard')

/** The two views of the split view, left and right. Never the same one twice. */
export type SplitPair = [BoardView, BoardView]

export function isBoardView(value: string | null, views: readonly BoardViewInfo[] = BOARD_VIEWS): value is BoardView {
  return views.some((view) => view.id === value)
}

/** The pair asked for, with board and calendar filling in for whatever is missing, unknown or repeated. */
export function splitPair(
  left: string | null,
  right: string | null,
  views: readonly BoardViewInfo[] = BOARD_VIEWS,
): SplitPair {
  const first = isBoardView(left, views) ? left : right === 'kanban' ? 'calendar' : 'kanban'
  const second = isBoardView(right, views) && right !== first ? right : first === 'calendar' ? 'kanban' : 'calendar'
  return [first, second]
}

/** Shows `view` on one side. If it was already on the other side, the two swap places. */
export function withSplitView(pair: SplitPair, side: 0 | 1, view: BoardView): SplitPair {
  const other = pair[1 - side] === view ? pair[side] : pair[1 - side]
  return side === 0 ? [view, other] : [other, view]
}
