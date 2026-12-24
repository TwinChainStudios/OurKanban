import type { AttachmentType } from '@app-types/blackboard'
import type { FormSpot } from './geometry'
import { Button } from '@components/shared/ui/button'
import { Input } from '@components/shared/ui/input'

interface SizeFields {
  width: number
  height: number
  onWidthChange: (v: number) => void
  onHeightChange: (v: number) => void
}

interface Props {
  /** Place in the view, on wide screens. Phones always show the form at the bottom. */
  spot?: FormSpot
  titleText: string
  attachmentType: AttachmentType
  onAttachmentTypeChange: (t: AttachmentType) => void
  textContent: string
  onTextContentChange: (v: string) => void
  linkUrl: string
  onLinkUrlChange: (v: string) => void
  onFileChange: (f: File | null) => void
  sizeFields?: SizeFields
  submitting: boolean
  submitLabel: string
  onSubmit: () => void
  onCancel: () => void
}

/** Boards are added by dragging them from the side list, not with this form. */
const TYPE_LABELS: Record<Exclude<AttachmentType, 'BLACKBOARD_REFERENCE'>, string> = {
  NONE: 'None',
  IMAGE: 'Image',
  PDF: 'PDF',
  LINK: 'Link',
}

const SPOT_CLASS: Record<FormSpot, string> = {
  bottom: 'sm:bottom-4 sm:left-1/2 sm:-translate-x-1/2',
  'bottom-left': 'sm:bottom-4 sm:left-0',
  'bottom-right': 'sm:bottom-4 sm:right-0',
  top: 'sm:bottom-auto sm:left-1/2 sm:top-12 sm:-translate-x-1/2',
  'top-left': 'sm:bottom-auto sm:left-0 sm:top-12',
  'top-right': 'sm:bottom-auto sm:right-0 sm:top-12',
}

export function BlackboardElementForm({
  spot = 'bottom',
  titleText,
  attachmentType,
  onAttachmentTypeChange,
  textContent,
  onTextContentChange,
  linkUrl,
  onLinkUrlChange,
  onFileChange,
  sizeFields,
  submitting,
  submitLabel,
  onSubmit,
  onCancel,
}: Props) {
  return (
    <div
      className={`fixed inset-x-0 bottom-[var(--keyboard,0px)] z-20 max-md:z-50 border-t border-border bg-background/95 p-4 backdrop-blur-sm sm:absolute sm:inset-x-auto sm:w-full sm:max-w-md sm:rounded-2xl sm:border ${SPOT_CLASS[spot]}`}
      data-over-page
      data-testid="element-form"
    >
      <p className="mb-2 text-[10px] font-semibold uppercase tracking-[0.15em] text-muted-foreground">{titleText}</p>

      {sizeFields && (
        <div className="mb-2 grid grid-cols-2 gap-2">
          <div>
            <label className="text-[10px] text-muted-foreground">Width (cells)</label>
            <Input
              type="number"
              min={1}
              value={sizeFields.width}
              onChange={(e) => sizeFields.onWidthChange(Math.max(1, Number(e.target.value) || 1))}
              className="border-border bg-card text-foreground-secondary"
            />
          </div>
          <div>
            <label className="text-[10px] text-muted-foreground">Height (cells)</label>
            <Input
              type="number"
              min={1}
              value={sizeFields.height}
              onChange={(e) => sizeFields.onHeightChange(Math.max(1, Number(e.target.value) || 1))}
              className="border-border bg-card text-foreground-secondary"
            />
          </div>
        </div>
      )}

      <div className="mb-3 grid grid-cols-4 gap-1.5">
        {(['NONE', 'IMAGE', 'PDF', 'LINK'] as const).map((t) => (
          <button
            key={t}
            type="button"
            onClick={() => onAttachmentTypeChange(t)}
            className={`rounded-md border py-1.5 max-md:py-2.5 text-xs font-medium transition ${
              attachmentType === t
                ? 'border-primary bg-primary/10 text-foreground-secondary'
                : 'border-border text-muted-foreground hover:border-border-hover'
            }`}
          >
            {TYPE_LABELS[t]}
          </button>
        ))}
      </div>

      <textarea
        value={textContent}
        onChange={(e) => onTextContentChange(e.target.value)}
        placeholder={attachmentType === 'NONE' ? 'Text content' : 'Text (optional)'}
        className="mb-2 min-h-[70px] w-full rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary placeholder:text-muted-foreground-subtle focus:outline-none focus:ring-1 focus:ring-ring"
      />

      {attachmentType === 'IMAGE' && (
        <Input
          type="file"
          accept="image/*"
          onChange={(e) => onFileChange(e.target.files?.[0] ?? null)}
          className="mb-2 border-border bg-card text-xs text-foreground-secondary"
        />
      )}

      {attachmentType === 'PDF' && (
        <Input
          type="file"
          accept="application/pdf,.pdf"
          onChange={(e) => onFileChange(e.target.files?.[0] ?? null)}
          className="mb-2 border-border bg-card text-xs text-foreground-secondary"
        />
      )}

      {attachmentType === 'LINK' && (
        <Input
          value={linkUrl}
          onChange={(e) => onLinkUrlChange(e.target.value)}
          placeholder="https://..."
          className="mb-2 border-border bg-card text-xs text-foreground-secondary placeholder:text-muted-foreground-subtle"
        />
      )}

      <div className="flex gap-2">
        <Button
          size="sm"
          onClick={onSubmit}
          disabled={submitting}
          className="max-md:h-11 flex-1 bg-primary text-primary-foreground hover:bg-primary/90"
        >
          {submitting ? 'Adding...' : submitLabel}
        </Button>
        <Button size="sm" variant="ghost" onClick={onCancel} className="max-md:h-11 text-muted-foreground">
          Cancel
        </Button>
      </div>
    </div>
  )
}