import { useEffect, useState } from 'react'
import type { BlackboardElementDto, BlackboardSummary } from '@app-types/blackboard'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'
import { usernameToColor } from '@lib/avatarColor'
import { BoardPreview } from './BoardPreview'
import { LinkPreviewCard } from './LinkPreviewCard'
import type { RemoteActivity } from './useBlackboardLive'
import { Trash2, SquareArrowOutUpRight, Pencil, Image as ImageIcon, FileText, Link2, GripVertical, Layers } from 'lucide-react'

export interface ElementHandlers {
  onDelete: (el: BlackboardElementDto) => void
  onSaveText: (el: BlackboardElementDto, text: string) => Promise<boolean>
  onSaveLink: (el: BlackboardElementDto, url: string) => Promise<boolean>
  onUploadImage: (el: BlackboardElementDto, file: File) => void
  onUploadPdf: (el: BlackboardElementDto, file: File) => void
  onDragStart: (e: React.DragEvent, elementId: number) => void
  onOpenBoard: (boardId: number) => void
  /** Called while text is being edited, so others see it as it is typed; null when cancelled. */
  onTyping: (elementId: number, text: string | null) => void
}

const TYPING_REPEAT_MS = 2000

interface Props {
  element: BlackboardElementDto
  /** For an element that shows a board: that board. */
  linkedBoard?: BlackboardSummary
  /** What someone else is doing to this element right now. */
  remote?: RemoteActivity
  projectId: number
  /** May move this element. */
  canManage: boolean
  /** May also resize it, delete it and change what it shows. */
  canEdit: boolean
  variant: 'grid' | 'shelf'
  style?: React.CSSProperties
  handlers: ElementHandlers
  onMouseDownMove?: (e: React.MouseEvent) => void
  onMouseDownResize?: (e: React.MouseEvent) => void
  onSendToShelf?: () => void
  /** On phones: a tap opens it, instead of having its buttons on it, and holding it moves it. */
  onOpen?: () => void
  onTouchStart?: (e: React.TouchEvent) => void
  held?: boolean
}

export function BlackboardElementCard({
  element,
  linkedBoard,
  remote,
  projectId,
  canManage,
  canEdit: mayEdit,
  variant,
  style,
  handlers,
  onMouseDownMove,
  onMouseDownResize,
  onSendToShelf,
  onOpen,
  onTouchStart,
  held = false,
}: Props) {
  const canEdit = mayEdit && !onOpen
  // A draft left open is only hidden while the element cannot be edited, and comes back afterwards.
  const [textOpen, setTextOpen] = useState(false)
  const isEditingText = textOpen && canEdit
  const [textDraft, setTextDraft] = useState(element.textContent ?? '')
  const [savingText, setSavingText] = useState(false)

  const [linkOpen, setLinkOpen] = useState(false)
  const isEditingLink = linkOpen && canEdit
  const [linkDraft, setLinkDraft] = useState(element.linkUrl ?? '')
  const [savingLink, setSavingLink] = useState(false)

  const hasVisualAttachment = element.attachmentType !== 'NONE'
  const isBoard = element.attachmentType === 'BLACKBOARD_REFERENCE'
  const text = remote?.text ?? element.textContent

  const { onTyping } = handlers
  useEffect(() => {
    if (!isEditingText) return
    onTyping(element.id, textDraft)
    // Repeated while the editor is open: silence means the author is gone.
    const timer = setInterval(() => onTyping(element.id, textDraft), TYPING_REPEAT_MS)
    return () => clearInterval(timer)
  }, [isEditingText, textDraft, element.id, onTyping])

  function cancelText() {
    setTextOpen(false)
    onTyping(element.id, null)
  }

  function startEditText() {
    setTextDraft(element.textContent ?? '')
    setTextOpen(true)
  }

  async function submitText() {
    setSavingText(true)
    const ok = await handlers.onSaveText(element, textDraft.trim())
    setSavingText(false)
    if (ok) setTextOpen(false)
  }

  function startEditLink() {
    setLinkDraft(element.linkUrl ?? '')
    setLinkOpen(true)
  }

  async function submitLink() {
    if (!linkDraft.trim()) return
    setSavingLink(true)
    const ok = await handlers.onSaveLink(element, linkDraft.trim())
    setSavingLink(false)
    if (ok) setLinkOpen(false)
  }

  function renderAttachment() {
    if (isBoard) {
      return linkedBoard ? (
        <div
          onDoubleClick={() => handlers.onOpenBoard(linkedBoard.info.id)}
          title={`Double-click to open ${linkedBoard.info.name}`}
          className="absolute inset-0 flex flex-col p-1.5"
          data-testid={`nested-board-${linkedBoard.info.id}`}
        >
          <BoardPreview board={linkedBoard} className="min-h-0 w-full flex-1" />
          <span className="shrink-0 truncate pt-0.5 text-center text-[10px] font-medium text-foreground-secondary">
            {linkedBoard.info.name}
          </span>
        </div>
      ) : (
        <div className="flex h-full items-center justify-center p-2 text-center text-[10px] text-muted-foreground-subtle">
          This blackboard no longer exists
        </div>
      )
    }

    if (element.attachmentType === 'IMAGE') {
      if (element.imageUrl) {
        return (
          <img
            src={element.imageUrl}
            alt=""
            className="absolute inset-0 h-full w-full bg-muted object-contain"
            draggable={false}
          />
        )
      }
      if (canEdit) {
        return (
          <label className="relative z-10 flex h-full w-full cursor-pointer flex-col items-center justify-center gap-1 text-muted-foreground-subtle">
            <ImageIcon className="h-5 w-5" />
            <span className="text-[10px]">Upload image</span>
            <input
              type="file"
              accept="image/*"
              className="hidden"
              onChange={(e) => {
                const f = e.target.files?.[0]
                if (f) handlers.onUploadImage(element, f)
              }}
            />
          </label>
        )
      }
      return null
    }

    if (element.attachmentType === 'PDF') {
      if (element.pdfUrl) {
        return (
          <button
            type="button"
            onDoubleClick={() => window.open(element.pdfUrl!, '_blank', 'noopener,noreferrer')}
            title={element.pdfFileName ?? 'Open PDF'}
            className="absolute inset-0 flex items-center justify-center bg-muted"
          >
            {element.pdfThumbnailUrl ? (
              <img
                src={element.pdfThumbnailUrl}
                alt=""
                className="h-full w-full object-contain"
                draggable={false}
              />
            ) : (
              <div className="flex flex-col items-center gap-1 px-2 text-muted-foreground-subtle">
                <FileText className="h-8 w-8" />
                <span className="max-w-full truncate text-[10px]">
                  {element.pdfFileName || 'PDF document'}
                </span>
              </div>
            )}
          </button>
        )
      }
      if (canEdit) {
        return (
          <label className="relative z-10 flex h-full w-full cursor-pointer flex-col items-center justify-center gap-1 text-muted-foreground-subtle">
            <FileText className="h-5 w-5" />
            <span className="text-[10px]">Upload PDF</span>
            <input
              type="file"
              accept="application/pdf,.pdf"
              className="hidden"
              onChange={(e) => {
                const f = e.target.files?.[0]
                if (f) handlers.onUploadPdf(element, f)
              }}
            />
          </label>
        )
      }
      return null
    }

    if (element.attachmentType === 'LINK') {
      if (isEditingLink) {
        return (
          <div
            onMouseDown={(e) => e.stopPropagation()}
            className="relative z-10 flex h-full flex-col gap-2 bg-background/95 p-2"
          >
            <Input
              value={linkDraft}
              onChange={(e) => setLinkDraft(e.target.value)}
              placeholder="https://..."
              autoFocus
              className="border-border bg-card text-xs text-foreground-secondary"
            />
            <div className="flex gap-1.5">
              <Button
                size="sm"
                onClick={submitLink}
                disabled={savingLink}
                className="h-7 flex-1 bg-primary text-primary-foreground hover:bg-primary/90"
              >
                Save
              </Button>
              <Button
                size="sm"
                variant="ghost"
                onClick={() => setLinkOpen(false)}
                className="h-7 text-muted-foreground"
              >
                Cancel
              </Button>
            </div>
          </div>
        )
      }
      if (element.linkUrl) {
        return (
          <div className="absolute inset-0">
            <LinkPreviewCard projectId={projectId} url={element.linkUrl} />
          </div>
        )
      }
      if (canEdit) {
        return (
          <button
            type="button"
            onMouseDown={(e) => e.stopPropagation()}
            onClick={startEditLink}
            className="relative z-10 flex h-full w-full flex-col items-center justify-center gap-1 text-muted-foreground-subtle"
          >
            <Link2 className="h-5 w-5" />
            <span className="text-[10px]">Add link</span>
          </button>
        )
      }
      return null
    }

    return null
  }

  return (
    <div
      onMouseDown={variant === 'grid' && !onOpen ? onMouseDownMove : undefined}
      onTouchStart={onTouchStart}
      data-holdable
      draggable={variant === 'shelf' && !onOpen}
      onDragStart={variant === 'shelf' ? (e) => handlers.onDragStart(e, element.id) : undefined}
      style={remote ? { ...style, outline: `2px solid ${usernameToColor(remote.username)}` } : style}
      className={`group relative overflow-hidden rounded-xl border border-border bg-background shadow-sm ${
        variant === 'shelf' ? 'shrink-0 cursor-grab active:cursor-grabbing' : ''
      } ${variant === 'grid' && canManage ? 'cursor-grab select-none active:z-20 active:cursor-grabbing' : ''} ${remote ? 'z-20' : ''} ${held ? 'z-20 scale-[1.03] shadow-xl ring-2 ring-primary' : ''}`}
      data-testid={`blackboard-element-${element.id}`}
      data-part="blackboard-element"
      data-kind={element.attachmentType}
    >
      {renderAttachment()}

      {/* Over links and the like, which are opened from the sheet. */}
      {onOpen && (
        <button type="button" onClick={onOpen} aria-label={text || linkedBoard?.info.name || 'Open element'} className="absolute inset-0 z-20" />
      )}

      {isEditingText ? (
        <div
          onMouseDown={(e) => e.stopPropagation()}
          className="relative z-10 flex h-full flex-col gap-2 bg-background/95 p-2"
        >
          <textarea
            value={textDraft}
            onChange={(e) => setTextDraft(e.target.value)}
            autoFocus
            className="min-h-0 flex-1 w-full resize-none rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring"
          />
          <div className="flex gap-1.5">
            <Button
              size="sm"
              onClick={submitText}
              disabled={savingText}
              className="h-7 flex-1 bg-primary text-primary-foreground hover:bg-primary/90"
            >
              Save
            </Button>
            <Button
              size="sm"
              variant="ghost"
              onClick={cancelText}
              className="h-7 text-muted-foreground"
            >
              Cancel
            </Button>
          </div>
        </div>
      ) : (
        text && (
          <p
            className={`line-clamp-[8] break-words p-2 text-xs text-foreground-secondary ${
              hasVisualAttachment
                ? 'absolute inset-x-0 bottom-0 z-10 bg-background/80 backdrop-blur-sm'
                : 'relative z-10 h-full'
            }`}
          >
            {text}
          </p>
        )
      )}

      {remote ? (
        <span
          className="absolute bottom-1.5 right-1.5 z-10 max-w-[90%] truncate rounded-full px-1.5 py-0.5 text-[9px] font-medium text-zinc-950"
          style={{ background: usernameToColor(remote.username) }}
          data-testid="remote-activity"
        >
          {remote.username} {remote.geometry ? 'is moving this' : 'is typing'}
        </span>
      ) : (
        <span
          className="absolute left-1.5 top-1.5 z-10 rounded-full bg-background/80 px-1.5 py-0.5 text-[9px] text-muted-foreground-subtle opacity-0 backdrop-blur-sm transition group-hover:opacity-100"
        >
          {element.creatorName || 'Unknown'}
        </span>
      )}

      {(canManage || linkedBoard) && !onOpen && (
        <div className="absolute right-1 top-1 z-10 flex gap-0.5 opacity-0 transition focus-within:opacity-100 group-hover:opacity-100">
          {linkedBoard && (
            <button
              onMouseDown={(e) => e.stopPropagation()}
              onClick={() => handlers.onOpenBoard(linkedBoard.info.id)}
              className="rounded-full bg-background/90 p-1 text-muted-foreground hover:text-foreground-secondary"
              title="Open blackboard"
            >
              <SquareArrowOutUpRight className="h-3 w-3" />
            </button>
          )}
          {canManage && (<>
          {variant === 'grid' && (
            <div
              draggable
              onMouseDown={(e) => e.stopPropagation()}
              onDragStart={(e) => handlers.onDragStart(e, element.id)}
              className="cursor-grab rounded-full bg-background/90 p-1 text-muted-foreground hover:text-foreground-secondary active:cursor-grabbing"
              title="Drag to shelf"
            >
              <GripVertical className="h-3 w-3" />
            </div>
          )}
          {variant === 'grid' && onSendToShelf && (
            <button
              onMouseDown={(e) => e.stopPropagation()}
              onClick={onSendToShelf}
              className="rounded-full bg-background/90 p-1 text-muted-foreground hover:text-foreground-secondary"
              title="Send to shelf"
            >
              <Layers className="h-3 w-3" />
            </button>
          )}
          {canEdit && !isEditingText && !isBoard && (
            <button
              disabled={remote?.text !== undefined}
              onMouseDown={(e) => e.stopPropagation()}
              onClick={startEditText}
              className="rounded-full bg-background/90 p-1 text-muted-foreground hover:text-foreground-secondary"
              title={remote?.text !== undefined ? `${remote.username} is editing this` : 'Edit text'}
            >
              <Pencil className="h-3 w-3" />
            </button>
          )}
          {canEdit && element.attachmentType === 'LINK' && element.linkUrl && !isEditingLink && (
            <button
              onMouseDown={(e) => e.stopPropagation()}
              onClick={startEditLink}
              className="rounded-full bg-background/90 p-1 text-muted-foreground hover:text-foreground-secondary"
              title="Edit link"
            >
              <Link2 className="h-3 w-3" />
            </button>
          )}
          {canEdit && (
            <button
              onMouseDown={(e) => e.stopPropagation()}
              onClick={() => handlers.onDelete(element)}
              className="rounded-full bg-background/90 p-1 text-destructive hover:bg-destructive/10"
              title={isBoard ? 'Remove from this board' : 'Delete'}
            >
              <Trash2 className="h-3 w-3" />
            </button>
          )}
          </>)}
        </div>
      )}

      {variant === 'grid' && canEdit && onMouseDownResize && (
        <div
          onMouseDown={onMouseDownResize}
          className="absolute bottom-0 right-0 z-10 h-3 w-3 cursor-se-resize opacity-0 transition group-hover:opacity-100"
        >
          <div className="absolute bottom-0.5 right-0.5 h-2 w-2 rounded-sm border-b-2 border-r-2 border-muted-foreground" />
        </div>
      )}
    </div>
  )
}