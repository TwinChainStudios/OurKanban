import { useState } from 'react'
import { Palette } from 'lucide-react'
import { Button } from '@components/shared/ui/button'
import { ThemesDialog } from './ThemesDialog'
import { useBoardEvents } from './useBoardEvents'
import { useProjectTheme } from './useProjectTheme'

interface Props {
  projectId: number
  view: string
  tasks: Parameters<typeof useBoardEvents>[1]
  events: Parameters<typeof useBoardEvents>[2]
  columns: Parameters<typeof useBoardEvents>[3]
  doneColumnIds: Set<number> | null
}

/** Shows the project's theme, and the button to change it. */
export function ProjectThemes({ projectId, view, tasks, events, columns, doneColumnIds }: Props) {
  const [open, setOpen] = useState(false)
  const { active, reload, applied } = useProjectTheme(projectId, view)
  useBoardEvents(applied, tasks, events, columns, doneColumnIds)

  return (
    <>
      <Button
        variant="ghost"
        size="sm"
        onClick={() => setOpen(true)}
        className="h-10 rounded-md border border-border bg-card/60 px-3 text-muted-foreground hover:bg-accent hover:text-accent-foreground"
        aria-label="Themes"
        title={active ? `Theme: ${active.name}` : 'Themes'}
        data-testid="themes-btn"
      >
        <Palette className="h-4 w-4" />
      </Button>
      <ThemesDialog projectId={projectId} open={open} onOpenChange={setOpen} activeId={active?.id ?? null} onChanged={reload} />
    </>
  )
}
