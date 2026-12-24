interface Props {
  columns: { id: number; name: string }[]
  value: number
  onChange: (columnId: number) => void
}

/** Moves a task to another column from its panel. */
export function ColumnSelect({ columns, value, onChange }: Props) {
  return (
    <label className="mt-4 block text-xs font-medium text-muted-foreground">
      Column
      <select
        value={value}
        onChange={(e) => onChange(Number(e.target.value))}
        className="mt-1 w-full rounded-md border border-border bg-card p-2 text-xs max-md:h-11 text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring"
        data-testid="task-column"
      >
        {columns.map((column) => (
          <option key={column.id} value={column.id}>
            {column.name}
          </option>
        ))}
      </select>
    </label>
  )
}
