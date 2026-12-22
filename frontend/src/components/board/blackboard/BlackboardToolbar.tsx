import { Button } from '@components/shared/ui/button'
import { Plus, Maximize2, X, Check } from 'lucide-react'
import { ZoomControls, type ZoomProps } from './ZoomControls'

interface Props extends ZoomProps {
  resizePanelOpen: boolean
  onToggleResizePanel: () => void
  placingActive: boolean
  onStartPlacing: () => void
  onCancelPlacing: () => void
  /** Leaves the editing layout. */
  onDone: () => void
}

export function BlackboardToolbar({
  zoom,
  onZoomIn,
  onZoomOut,
  onAutoZoom,
  resizePanelOpen,
  onToggleResizePanel,
  placingActive,
  onStartPlacing,
  onCancelPlacing,
  onDone,
}: Props) {
  return (
    <div className="mb-4 flex flex-wrap items-center gap-3 shrink-0">
      <p className="text-xs text-muted-foreground">
        Click two cells to place an element. Drag to move, drag the corner to resize.
      </p>

      <div className="flex flex-wrap items-center gap-2 md:ml-auto">
        <Button
          size="sm"
          variant="outline"
          onClick={onToggleResizePanel}
          className={`border-border bg-transparent text-foreground-secondary hover:bg-accent hover:text-accent-foreground hover:text-foreground ${
            resizePanelOpen ? 'border-border-hover bg-accent' : ''
          }`}
        >
          {resizePanelOpen ? <X className="mr-2 h-4 w-4" /> : <Maximize2 className="mr-2 h-4 w-4" />}
          {resizePanelOpen ? 'Stop resizing' : 'Resize grid'}
        </Button>

        <ZoomControls zoom={zoom} onZoomIn={onZoomIn} onZoomOut={onZoomOut} onAutoZoom={onAutoZoom} />

        {placingActive ? (
          <Button size="sm" variant="ghost" onClick={onCancelPlacing} className="text-muted-foreground">
            <X className="mr-2 h-4 w-4" />
            Cancel placement
          </Button>
        ) : (
          <Button
            size="sm"
            onClick={onStartPlacing}
            className="bg-primary text-primary-foreground hover:bg-primary/90"
            data-testid="add-element-btn"
          >
            <Plus className="mr-2 h-4 w-4" />
            Add element
          </Button>
        )}

        <Button
          size="sm"
          variant="outline"
          onClick={onDone}
          title="Hide the panels and buttons"
          className="border-border bg-transparent text-foreground-secondary hover:bg-accent hover:text-foreground"
        >
          <Check className="mr-2 h-4 w-4" />
          Done editing
        </Button>
      </div>
    </div>
  )
}