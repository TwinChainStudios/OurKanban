import { useEffect, useState, type RefObject } from 'react'

interface Props {
  scrollerRef: RefObject<HTMLElement | null>
  names: string[]
}

/** On phones, which of the columns is on screen. Touching one goes to it. */
export function ColumnDots({ scrollerRef, names }: Props) {
  const [active, setActive] = useState(0)

  useEffect(() => {
    const scroller = scrollerRef.current
    if (!scroller) return
    const sync = () => {
      const middle = scroller.getBoundingClientRect().left + scroller.clientWidth / 2
      const distances = [...scroller.children].map((child) => {
        const { left, width } = child.getBoundingClientRect()
        return Math.abs(left + width / 2 - middle)
      })
      setActive(distances.indexOf(Math.min(...distances)))
    }
    sync()
    scroller.addEventListener('scroll', sync, { passive: true })
    return () => scroller.removeEventListener('scroll', sync)
  }, [scrollerRef, names.length])

  if (names.length < 2) return null

  return (
    <nav className="flex shrink-0 justify-center" aria-label="Columns">
      {names.map((name, index) => (
        <button
          key={index}
          type="button"
          aria-label={name}
          aria-current={index === active ? 'true' : undefined}
          onClick={() => scrollerRef.current?.children[index]?.scrollIntoView({ behavior: 'smooth', inline: 'center', block: 'nearest' })}
          className="flex h-6 min-w-0 items-center px-1.5"
        >
          <span
            className={`h-1.5 rounded-full transition-[width,background-color] ${index === active ? 'w-5 bg-foreground/70' : 'w-1.5 bg-foreground/25'}`}
          />
        </button>
      ))}
    </nav>
  )
}
