import { ChevronDown } from 'lucide-react'
import { usePhone } from '@hooks/usePhone'

interface ChoiceProps<T extends string> {
  label: string
  options: readonly { id: T; label: string }[]
  /** Null when none of them applies. */
  value: T | null
  onChange: (value: T) => void
  testId: string
  /** On phones, a list that opens instead of a button for each option. */
  compact?: boolean
}

/** A row of buttons to pick one of a few options. */
export function Choice<T extends string>({ label, options, value, onChange, testId, compact = false }: ChoiceProps<T>) {
  const phone = usePhone()

  if (compact && phone) {
    return (
      <label className="relative flex h-9 min-w-0 flex-1 items-center rounded-full border border-border pl-3 text-xs text-muted-foreground" data-testid={testId}>
        <span className="shrink-0">{label}</span>
        <select
          value={value ?? ''}
          onChange={(e) => onChange(e.target.value as T)}
          className="h-full min-w-0 flex-1 appearance-none rounded-full bg-transparent pl-1.5 pr-7 font-medium text-foreground outline-none focus-visible:ring-2 focus-visible:ring-ring"
        >
          {/* Without it the first option would look chosen, and choosing it would do nothing. */}
          {value === null && <option value="" disabled hidden />}
          {options.map((option) => (
            <option key={option.id} value={option.id} className="bg-background">
              {option.label}
            </option>
          ))}
        </select>
        <ChevronDown className="pointer-events-none absolute right-2.5 h-3.5 w-3.5" />
      </label>
    )
  }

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
