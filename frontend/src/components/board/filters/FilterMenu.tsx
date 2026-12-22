import type { ReactNode } from 'react'
import { ChevronDown } from 'lucide-react'
import {
  DropdownMenu,
  DropdownMenuCheckboxItem,
  DropdownMenuContent,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'

export interface FilterOption<T extends string | number> {
  id: T
  label: string
  icon?: ReactNode
  count: number
}

interface Props<T extends string | number> {
  label: string
  icon: ReactNode
  options: FilterOption<T>[]
  selected: T[]
  onChange: (selected: T[]) => void
  testId: string
}

/** A dropdown that selects any number of options. */
export function FilterMenu<T extends string | number>({ label, icon, options, selected, onChange, testId }: Props<T>) {
  const active = selected.length > 0
  const onlyLabel = selected.length === 1 ? options.find((o) => o.id === selected[0])?.label : undefined

  function toggle(id: T) {
    onChange(selected.includes(id) ? selected.filter((s) => s !== id) : [...selected, id])
  }

  return (
    <DropdownMenu modal={false}>
      <DropdownMenuTrigger
        className={`flex h-8 max-w-[14rem] items-center gap-1.5 rounded-full border px-3 text-xs transition outline-none focus-visible:ring-2 focus-visible:ring-inset focus-visible:ring-ring ${
          active
            ? 'border-foreground/40 bg-accent text-accent-foreground'
            : 'border-border text-muted-foreground hover:border-border-hover hover:text-foreground-secondary'
        }`}
        data-testid={testId}
      >
        {icon}
        <span className="truncate">{onlyLabel ? `${label}: ${onlyLabel}` : label}</span>
        {selected.length > 1 && (
          <span className="rounded-full bg-primary px-1.5 text-[10px] font-semibold leading-4 text-primary-foreground">
            {selected.length}
          </span>
        )}
        <ChevronDown className="h-3.5 w-3.5 shrink-0 opacity-60" />
      </DropdownMenuTrigger>
      <DropdownMenuContent align="start" className="max-h-80 w-56 overflow-y-auto">
        {options.map((option) => (
          <DropdownMenuCheckboxItem
            key={option.id}
            checked={selected.includes(option.id)}
            onCheckedChange={() => toggle(option.id)}
            // Stay open so several options can be picked in one go.
            onSelect={(e) => e.preventDefault()}
            className="gap-2"
          >
            {option.icon}
            <span className="min-w-0 flex-1 truncate">{option.label}</span>
            <span className="text-xs tabular-nums text-muted-foreground">{option.count}</span>
          </DropdownMenuCheckboxItem>
        ))}
      </DropdownMenuContent>
    </DropdownMenu>
  )
}
