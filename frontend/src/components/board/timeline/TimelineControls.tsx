import { GROUPINGS, ZOOMS, type Grouping, type Zoom } from '@lib/timeline'

interface Props {
  grouping: Grouping
  onGroupingChange: (grouping: Grouping) => void
  zoom: Zoom
  onZoomChange: (zoom: Zoom) => void
  onToday: () => void
}

export function TimelineControls({ grouping, onGroupingChange, zoom, onZoomChange, onToday }: Props) {
  return (
    <div className="mb-3 flex shrink-0 flex-wrap items-center gap-x-4 gap-y-2">
      <Choice label="Group by" options={GROUPINGS} value={grouping} onChange={onGroupingChange} testId="timeline-group" />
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

interface ChoiceProps<T extends string> {
  label: string
  options: readonly { id: T; label: string }[]
  value: T
  onChange: (value: T) => void
  testId: string
}

function Choice<T extends string>({ label, options, value, onChange, testId }: ChoiceProps<T>) {
  return (
    <div className="flex items-center gap-2" role="group" aria-label={label} data-testid={testId}>
      <span className="hidden text-xs text-muted-foreground sm:inline">{label}</span>
      <div className="flex h-8 items-center rounded-full border border-border p-0.5">
        {options.map((option) => (
          <button
            key={option.id}
            type="button"
            aria-pressed={option.id === value}
            onClick={() => onChange(option.id)}
            className={`h-full rounded-full px-2.5 text-xs transition ${
              option.id === value
                ? 'bg-primary text-primary-foreground'
                : 'text-muted-foreground hover:text-foreground-secondary'
            }`}
          >
            {option.label}
          </button>
        ))}
      </div>
    </div>
  )
}
