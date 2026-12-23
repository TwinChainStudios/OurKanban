import { useState } from 'react'

interface Props {
  title: string
  onRename: (name: string) => void
  className?: string
}

/** The name of a lane, which is changed by writing over it. */
export function LaneName({ title, onRename, className = '' }: Props) {
  // What is being written, or null when it isn't being changed.
  const [draft, setDraft] = useState<string | null>(null)

  function finish() {
    if (draft !== null && draft.trim() !== title) onRename(draft)
    setDraft(null)
  }

  return (
    <input
      value={draft ?? title}
      onChange={(e) => setDraft(e.target.value)}
      onBlur={finish}
      onKeyDown={(e) => {
        if (e.key === 'Enter') e.currentTarget.blur()
        if (e.key === 'Escape') setDraft(null)
      }}
      maxLength={60}
      title="Rename"
      aria-label={`Name of ${title}`}
      className={`min-w-0 flex-1 text-ellipsis rounded-md border border-transparent bg-transparent px-2 py-1 font-heading text-sm font-medium text-foreground-secondary outline-none hover:border-border focus:border-border focus:bg-background focus-visible:ring-2 focus-visible:ring-ring ${className}`}
    />
  )
}
