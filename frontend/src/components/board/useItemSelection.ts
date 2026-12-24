import { useCallback, useEffect, useState } from 'react'

export type ItemType = 'task' | 'event'

/** The task or event whose details are open. Clicking anywhere else closes them. */
export function useItemSelection() {
  const [selected, setSelected] = useState<{ id: string; type: ItemType } | null>(null)

  const selectItem = useCallback((id: string | null, type: ItemType | null) => {
    setSelected(id && type ? { id, type } : null)
  }, [])

  useEffect(() => {
    if (!selected) return
    function handleClickOutside(event: MouseEvent) {
      const target = event.target as HTMLElement
      if (
        target.closest('[data-task-item="true"]') ||
        target.closest('[data-task-sidebar="true"]') ||
        target.closest('[data-radix-portal]') ||
        target.closest('.fixed')
      ) {
        return
      }
      setSelected(null)
    }

    document.addEventListener('mousedown', handleClickOutside)
    return () => document.removeEventListener('mousedown', handleClickOutside)
  }, [selected])

  return { selectedItemId: selected?.id ?? null, selectedItemType: selected?.type ?? null, selectItem }
}
