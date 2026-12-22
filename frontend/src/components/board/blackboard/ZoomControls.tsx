import { Scan, ZoomIn, ZoomOut } from 'lucide-react'
import { ZOOM_MAX, ZOOM_MIN } from './useBoardLayout'

export interface ZoomProps {
  zoom: number
  onZoomIn: () => void
  onZoomOut: () => void
  onAutoZoom: () => void
}

export function ZoomControls({ zoom, onZoomIn, onZoomOut, onAutoZoom }: ZoomProps) {
  return (
    <div className="flex items-center gap-1 rounded-md border border-border bg-card/20 p-0.5">
      <button
        type="button"
        onClick={onZoomOut}
        disabled={zoom <= ZOOM_MIN}
        title="Zoom out"
        className="rounded p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground hover:text-foreground disabled:opacity-30"
      >
        <ZoomOut className="h-3.5 w-3.5" />
      </button>
      <span className="w-10 text-center text-[10px] text-muted-foreground-subtle">
        {Math.round(zoom * 100)}%
      </span>
      <button
        type="button"
        onClick={onZoomIn}
        disabled={zoom >= ZOOM_MAX}
        title="Zoom in"
        className="rounded p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground hover:text-foreground disabled:opacity-30"
      >
        <ZoomIn className="h-3.5 w-3.5" />
      </button>
      <button
        type="button"
        onClick={onAutoZoom}
        title="Fit to view"
        className="rounded p-1.5 text-muted-foreground hover:bg-accent hover:text-accent-foreground hover:text-foreground"
      >
        <Scan className="h-3.5 w-3.5" />
      </button>
    </div>
  )
}
