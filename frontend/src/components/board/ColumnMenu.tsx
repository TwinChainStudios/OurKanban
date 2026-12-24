import { useState } from 'react'
import { ArrowLeft, ArrowRight, MoreVertical, Trash2 } from 'lucide-react'
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from '@components/shared/ui/dropdown-menu'
import { ConfirmActionDialog } from '@components/homeManagement/ConfirmActionDialog'

interface Props {
  name: string
  /** Each one is left out when it can't be done. */
  onLeft?: () => void
  onRight?: () => void
  onRemove?: () => void
}

/** What can be done with a column on phones, where there is no room to drag it. */
export function ColumnMenu({ name, onLeft, onRight, onRemove }: Props) {
  const [removing, setRemoving] = useState(false)

  return (
    <>
      <DropdownMenu>
        <DropdownMenuTrigger
          aria-label={`Options for ${name}`}
          className="flex h-11 w-9 shrink-0 items-center justify-center rounded-full text-muted-foreground"
        >
          <MoreVertical className="h-4 w-4" />
        </DropdownMenuTrigger>
        <DropdownMenuContent align="end" className="[&_[role=menuitem]]:h-11">
          <DropdownMenuItem disabled={!onLeft} onSelect={onLeft}>
            <ArrowLeft className="mr-2 h-4 w-4" /> Move left
          </DropdownMenuItem>
          <DropdownMenuItem disabled={!onRight} onSelect={onRight}>
            <ArrowRight className="mr-2 h-4 w-4" /> Move right
          </DropdownMenuItem>
          {onRemove && (
            <DropdownMenuItem onSelect={() => setRemoving(true)} className="text-destructive">
              <Trash2 className="mr-2 h-4 w-4" /> Delete column
            </DropdownMenuItem>
          )}
        </DropdownMenuContent>
      </DropdownMenu>
      <ConfirmActionDialog
        open={removing}
        onOpenChange={setRemoving}
        onConfirm={async () => onRemove?.()}
        title="Delete column"
        description={
          <>
            Delete <strong>{name}</strong> and the tasks in it?
          </>
        }
        confirmText="Delete"
        testId="delete-column-dialog"
      />
    </>
  )
}
