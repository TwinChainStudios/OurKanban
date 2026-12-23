import { useState, type ReactNode } from 'react'
import { ChevronDown } from 'lucide-react'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'
import { withSplitView, type BoardView, type BoardViewInfo, type SplitPair } from './boardViews'

interface Props {
  /** The views to choose from. */
  views: readonly BoardViewInfo[]
  pair: SplitPair
  onPairChange: (pair: SplitPair) => void
  /** `headerSlot` is where the view can put its own controls. */
  renderView: (view: BoardView, headerSlot: HTMLElement | null) => ReactNode
}

/** Any two views of the project side by side, or one above the other on small screens. */
export function SplitView({ views, pair, onPairChange, renderView }: Props) {
  return (
    // On wide screens it takes exactly the height left on the page, so each side scrolls on its own.
    <div className="relative flex-1 md:min-h-[30rem]" data-testid="split-view">
      <div className="flex flex-col gap-6 md:absolute md:inset-0 md:flex-row">
        <SplitPane side="left" views={views} view={pair[0]} onViewChange={(view) => onPairChange(withSplitView(pair, 0, view))} renderView={renderView} />
        <div className="h-px shrink-0 bg-border md:h-auto md:w-px" />
        <SplitPane side="right" views={views} view={pair[1]} onViewChange={(view) => onPairChange(withSplitView(pair, 1, view))} renderView={renderView} />
      </div>
    </div>
  )
}

interface PaneProps {
  side: 'left' | 'right'
  views: Props['views']
  view: BoardView
  onViewChange: (view: BoardView) => void
  renderView: Props['renderView']
}

function SplitPane({ side, views, view, onViewChange, renderView }: PaneProps) {
  const [headerSlot, setHeaderSlot] = useState<HTMLElement | null>(null)
  const { label, icon: Icon } = views.find((v) => v.id === view)!

  return (
    <section className="flex min-w-0 flex-col md:flex-1" aria-label={label} data-testid={`split-pane-${side}`} data-view={view}>
      <div className="mb-3 flex shrink-0 flex-wrap items-center gap-2">
        <DropdownMenu modal={false}>
          <DropdownMenuTrigger
            className="flex h-8 items-center gap-2 rounded-full border border-border px-3 text-xs text-foreground-secondary transition hover:border-border-hover hover:text-foreground"
            aria-label={`View on this side: ${label}`}
            data-testid={`split-select-${side}`}
          >
            <Icon className="h-3.5 w-3.5" />
            {label}
            <ChevronDown className="h-3.5 w-3.5 text-muted-foreground" />
          </DropdownMenuTrigger>
          <DropdownMenuContent align="start">
            {views.map((option) => (
              <DropdownMenuItem
                key={option.id}
                onSelect={() => onViewChange(option.id)}
                className={option.id === view ? 'font-semibold text-foreground' : ''}
              >
                <option.icon className="mr-2 h-4 w-4" />
                {option.label}
              </DropdownMenuItem>
            ))}
          </DropdownMenuContent>
        </DropdownMenu>
        <div ref={setHeaderSlot} className="ml-auto flex items-center gap-2 empty:hidden" />
      </div>
      <div className="flex min-h-0 flex-1 flex-col md:[&>*]:min-h-0">{renderView(view, headerSlot)}</div>
    </section>
  )
}
