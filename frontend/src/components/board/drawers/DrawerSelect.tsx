import type { Drawer } from '@app-types/drawer'

interface Props {
  drawers: Drawer[]
  /** Null when the task is in no drawer. */
  value: number | null
  onChange: (drawerId: number | null) => void
}

/** Puts a task in a drawer from its panel. */
export function DrawerSelect({ drawers, value, onChange }: Props) {
  return (
    <label className="block text-xs font-medium text-muted-foreground">
      Drawer
      <select
        value={value ?? ''}
        onChange={(e) => onChange(e.target.value ? Number(e.target.value) : null)}
        className="mt-1 w-full rounded-md border border-border bg-card p-2 text-xs max-md:h-11 text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring"
        data-testid="task-drawer"
      >
        <option value="">No drawer</option>
        {drawers.map((drawer) => (
          <option key={drawer.id} value={drawer.id}>
            {drawer.name}
          </option>
        ))}
      </select>
    </label>
  )
}
