import type { FilterOption } from './FilterMenu'

interface Props<T extends string | number> {
  label: string
  options: FilterOption<T>[]
  selected: T[]
  onChange: (selected: T[]) => void
}

/** Selects any number of options, with all of them in sight. */
export function FilterChips<T extends string | number>({ label, options, selected, onChange }: Props<T>) {
  return (
    <section aria-label={label}>
      <h2 className="mb-2 text-xs font-semibold text-muted-foreground">{label}</h2>
      <div className="flex flex-wrap gap-2">
        {options.map(({ id, label: name, icon, count }) => {
          const on = selected.includes(id)
          return (
            <button
              key={id}
              type="button"
              aria-pressed={on}
              onClick={() => onChange(on ? selected.filter((s) => s !== id) : [...selected, id])}
              className={`flex h-10 max-w-full items-center gap-2 rounded-full border px-3 text-sm transition ${
                on ? 'border-primary bg-accent font-medium text-foreground' : 'border-border text-muted-foreground'
              }`}
            >
              {icon}
              <span className="truncate">{name}</span>
              <span className="text-xs tabular-nums text-muted-foreground">{count}</span>
            </button>
          )
        })}
      </div>
    </section>
  )
}
