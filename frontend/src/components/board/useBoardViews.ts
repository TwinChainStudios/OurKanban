import { useSearchParams } from 'react-router-dom'
import { usePhone } from '@hooks/usePhone'
import { isBoardView, splitPair, type BoardView, type BoardViewInfo, type SplitPair } from './boardViews'

/**
 * Which view is open, and which two are in the split view. Both are in the URL
 * (?view=split&left=kanban&right=timeline), so they survive a reload.
 */
export function useBoardViews(views: readonly BoardViewInfo[]) {
  const [searchParams, setSearchParams] = useSearchParams()
  // Without a view, a link to a blackboard (?board=3) opens that tab.
  const requested = searchParams.get('view') ?? (searchParams.has('board') ? 'blackboard' : 'kanban')
  const split = splitPair(searchParams.get('left'), searchParams.get('right'), views)
  const phone = usePhone()
  let view: BoardView | 'split' = requested === 'split' || isBoardView(requested, views) ? requested : 'kanban'
  // Phones have no room for two views, so a link to them opens the first one.
  if (phone && view === 'split') view = split[0]

  function set(params: Record<string, string>) {
    setSearchParams(
      (prev) => {
        for (const [name, value] of Object.entries(params)) prev.set(name, value)
        return prev
      },
      { replace: true },
    )
  }

  return {
    view,
    split,
    openView: (next: string) => set({ view: next }),
    openSplit: ([left, right]: SplitPair) => set({ left, right }),
  }
}
