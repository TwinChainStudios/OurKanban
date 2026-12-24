import { useState } from 'react'
import { createPortal } from 'react-dom'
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
  /** Another place for the button. Null while that place doesn't exist yet. */
  slot?: HTMLElement | null
}

/** Shows the project's theme, and the button to change it. */
export function ProjectThemes({ projectId, view, tasks, events, columns, doneColumnIds, slot }: Props) {
  const [open, setOpen] = useState(false)
  const { active, reload, applied } = useProjectTheme(projectId, view)
  useBoardEvents(applied, tasks, events, columns, doneColumnIds)

  const button = (
    <Button
      variant="ghost"
      size="sm"
      onClick={() => setOpen(true)}
      className={`text-muted-foreground hover:bg-accent hover:text-accent-foreground ${
        slot ? 'h-11 w-11 px-0' : 'h-10 rounded-md border border-border bg-card/60 px-3'
      }`}
      aria-label="Themes"
      title={active ? `Theme: ${active.name}` : 'Themes'}
      data-testid="themes-btn"
    >
      <Palette className={slot ? 'h-5 w-5' : 'h-4 w-4'} />
    </Button>
  )

  return (
    <>
      {slot === undefined ? button : slot && createPortal(button, slot)}
      <ThemesDialog projectId={projectId} open={open} onOpenChange={setOpen} activeId={active?.id ?? null} onChanged={reload} />
    </>
  )
}
