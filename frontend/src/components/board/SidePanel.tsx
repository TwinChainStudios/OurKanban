import type { ReactNode } from 'react'
import { Sheet } from '@components/shared/ui/sheet'
import { usePhone } from '@hooks/usePhone'

interface Props {
  label: string
  onClose: () => void
  className?: string
  children: ReactNode
}

/** Details next to a view, or over it as a sheet on phones. */
export function SidePanel({ label, onClose, className = '', children }: Props) {
  const phone = usePhone()
  if (phone) {
    return (
      <Sheet label={label} onClose={onClose} data-task-sidebar="true" data-part="panel">
        {children}
      </Sheet>
    )
  }
  return (
    <div
      data-task-sidebar="true"
      data-part="panel"
      className={`z-10 flex h-full w-80 shrink-0 flex-col justify-between overflow-y-auto rounded-xl border bg-background p-5 ${className}`}
    >
      {children}
    </div>
  )
}
