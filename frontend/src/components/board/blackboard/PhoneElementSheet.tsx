import { useState, type ReactNode } from 'react'
import { ExternalLink, FileText, Layers, LayoutGrid, Minus, Plus, SquareArrowOutUpRight, Trash2 } from 'lucide-react'
import type { BlackboardElementDto, BlackboardSummary } from '@app-types/blackboard'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'
import { Sheet } from '@components/shared/ui/sheet'
import { BoardPreview } from './BoardPreview'
import type { ElementHandlers } from './BlackboardElementCard'

interface Props {
  element: BlackboardElementDto
  linkedBoard?: BlackboardSummary
  canManage: boolean
  /** Someone else who is writing its text now. */
  typing?: string
  handlers: ElementHandlers
  /** The biggest it can be where it is. Without it, it is on the shelf. */
  room?: { width: number; height: number }
  onResize: (width: number, height: number) => void
  onToShelf: () => void
  onToBoard: () => void
  onClose: () => void
}

/** Everything about an element of a blackboard at a readable size, with buttons big enough for a finger. */
export function PhoneElementSheet({
  element,
  linkedBoard,
  canManage,
  typing,
  handlers,
  room,
  onResize,
  onToShelf,
  onToBoard,
  onClose,
}: Props) {
  const [text, setText] = useState(element.textContent ?? '')
  const [link, setLink] = useState(element.linkUrl ?? '')
  const [saving, setSaving] = useState(false)
  const { attachmentType: type, imageUrl, pdfUrl, linkUrl } = element
  const changed = text.trim() !== (element.textContent ?? '') || (type === 'LINK' && link.trim() !== (linkUrl ?? ''))

  async function save() {
    setSaving(true)
    let saved = true
    if (text.trim() !== (element.textContent ?? '')) saved = await handlers.onSaveText(element, text.trim())
    if (saved && type === 'LINK' && link.trim() && link.trim() !== linkUrl) saved = await handlers.onSaveLink(element, link.trim())
    setSaving(false)
    if (saved) onClose()
  }

  /** Runs something that leaves nothing to see here. */
  const then = (action: () => void) => () => {
    onClose()
    action()
  }

  return (
    <Sheet label="Element" onClose={onClose} className="space-y-4" data-testid="element-sheet">
      {imageUrl && <img src={imageUrl} alt="" className="max-h-[45dvh] w-full rounded-xl bg-muted object-contain" />}
      {linkedBoard && <BoardPreview board={linkedBoard} className="h-40 w-full" />}

      {type === 'BLACKBOARD_REFERENCE' ? (
        <p className="text-center text-sm font-medium">{linkedBoard?.info.name ?? 'This blackboard no longer exists'}</p>
      ) : canManage ? (
        <label className="block text-xs font-medium text-muted-foreground">
          Text
          <textarea
            value={text}
            onChange={(e) => setText(e.target.value)}
            disabled={typing !== undefined}
            rows={4}
            className="mt-1 w-full rounded-lg border border-border bg-card p-3 leading-snug text-foreground-secondary outline-none focus-visible:ring-2 focus-visible:ring-ring disabled:opacity-60"
          />
          {typing && <span>{typing} is editing this</span>}
        </label>
      ) : (
        element.textContent && <p className="whitespace-pre-wrap break-words text-sm text-foreground-secondary">{element.textContent}</p>
      )}
      {type === 'LINK' && canManage && (
        <label className="block text-xs font-medium text-muted-foreground">
          Link
          <Input type="url" value={link} onChange={(e) => setLink(e.target.value)} placeholder="https://..." className="mt-1" />
        </label>
      )}
      {changed && canManage && (
        // Over the rest of the sheet, which can wait until the text is saved.
        <div className="sticky bottom-0 z-10 bg-background py-2">
          <Button onClick={() => void save()} disabled={saving || typing !== undefined} className="h-11 w-full bg-primary text-primary-foreground">
            {saving ? 'Saving...' : 'Save'}
          </Button>
        </div>
      )}

      {canManage && room && (
        <div className="grid grid-cols-2 gap-3">
          <Stepper label="Width" value={element.width} max={room.width} onChange={(width) => onResize(width, element.height)} />
          <Stepper label="Height" value={element.height} max={room.height} onChange={(height) => onResize(element.width, height)} />
        </div>
      )}

      <div className="divide-y divide-border rounded-xl border border-border">
        {linkedBoard && (
          <Row icon={<SquareArrowOutUpRight className="h-4 w-4" />} onClick={then(() => handlers.onOpenBoard(linkedBoard.info.id))}>
            Open blackboard
          </Row>
        )}
        {linkUrl && (
          <Row icon={<ExternalLink className="h-4 w-4" />} onClick={() => window.open(linkUrl, '_blank', 'noopener,noreferrer')}>
            Open link
          </Row>
        )}
        {pdfUrl && (
          <Row icon={<FileText className="h-4 w-4" />} onClick={() => window.open(pdfUrl, '_blank', 'noopener,noreferrer')}>
            Open {element.pdfFileName ?? 'PDF'}
          </Row>
        )}
        {canManage &&
          (room ? (
            <Row icon={<Layers className="h-4 w-4" />} onClick={then(onToShelf)}>
              Move to the shelf
            </Row>
          ) : (
            <Row icon={<LayoutGrid className="h-4 w-4" />} onClick={then(onToBoard)}>
              Put on the board
            </Row>
          ))}
        {canManage && (
          <Row icon={<Trash2 className="h-4 w-4" />} onClick={then(() => handlers.onDelete(element))} danger>
            {linkedBoard ? 'Remove from this board' : 'Delete'}
          </Row>
        )}
      </div>
      {element.creatorName && <p className="text-center text-xs text-muted-foreground">Added by {element.creatorName}</p>}
    </Sheet>
  )
}

function Row({ icon, onClick, danger = false, children }: { icon: ReactNode; onClick: () => void; danger?: boolean; children: ReactNode }) {
  return (
    <button
      type="button"
      onClick={onClick}
      className={`flex h-12 w-full items-center gap-3 px-4 text-left text-sm ${danger ? 'text-destructive' : 'text-foreground-secondary'}`}
    >
      {icon}
      <span className="truncate">{children}</span>
    </button>
  )
}

function Stepper({ label, value, max, onChange }: { label: string; value: number; max: number; onChange: (value: number) => void }) {
  const buttonClass = 'flex h-11 w-11 items-center justify-center rounded-lg text-foreground-secondary disabled:opacity-30'
  return (
    <div role="group" aria-label={label}>
      <span className="text-xs font-medium text-muted-foreground">{label}</span>
      <div className="mt-1 flex items-center justify-between rounded-lg border border-border">
        <button type="button" aria-label={`Less ${label.toLowerCase()}`} disabled={value <= 1} onClick={() => onChange(value - 1)} className={buttonClass}>
          <Minus className="h-4 w-4" />
        </button>
        <span className="text-sm tabular-nums">{value}</span>
        <button type="button" aria-label={`More ${label.toLowerCase()}`} disabled={value >= max} onClick={() => onChange(value + 1)} className={buttonClass}>
          <Plus className="h-4 w-4" />
        </button>
      </div>
    </div>
  )
}
