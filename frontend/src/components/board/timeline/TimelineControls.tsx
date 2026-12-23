import { Choice } from '../Choice'
import { ZOOMS, type Grouping, type Zoom } from '@lib/timeline'

interface Props {
  groupings: readonly { id: Grouping; label: string }[]
  grouping: Grouping
  onGroupingChange: (grouping: Grouping) => void
  zoom: Zoom
  onZoomChange: (zoom: Zoom) => void
  onToday: () => void
}

export function TimelineControls({ groupings, grouping, onGroupingChange, zoom, onZoomChange, onToday }: Props) {
  return (
    <div className="mb-3 flex shrink-0 flex-wrap items-center gap-x-4 gap-y-2">
      <Choice label="Group by" options={groupings} value={grouping} onChange={onGroupingChange} testId="timeline-group" />
      <div className="flex items-center gap-2 sm:ml-auto">
        <Choice label="Zoom" options={ZOOMS} value={zoom} onChange={onZoomChange} testId="timeline-zoom" />
        <button
          type="button"
          onClick={onToday}
          className="h-8 rounded-full border border-border px-3 text-xs text-muted-foreground transition hover:border-border-hover hover:text-foreground-secondary"
        >
          Today
        </button>
      </div>
    </div>
  )
}
