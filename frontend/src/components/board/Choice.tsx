interface ChoiceProps<T extends string> {
  label: string
  options: readonly { id: T; label: string }[]
  /** Null when none of them applies. */
  value: T | null
  onChange: (value: T) => void
  testId: string
}

/** A row of buttons to pick one of a few options. */
export function Choice<T extends string>({ label, options, value, onChange, testId }: ChoiceProps<T>) {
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
