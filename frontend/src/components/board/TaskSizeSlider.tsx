import { Square } from 'lucide-react'
import { TASK_SIZE } from '@lib/taskSize'

interface Props {
  size: number
  onChange: (size: number) => void
}

/** Makes the board's tasks smaller, to see more of them, or bigger. Double click resets it. */
export function TaskSizeSlider({ size, onChange }: Props) {
  return (
    <div className="ml-auto flex h-8 items-center gap-2 text-muted-foreground max-md:h-10" title="Task size (double click to reset)">
      <span className="mr-2 text-xs font-semibold md:hidden">Task size</span>
      <Square className="h-2.5 w-2.5" aria-hidden />
      <input
        type="range"
        min={TASK_SIZE.min}
        max={TASK_SIZE.max}
        step={TASK_SIZE.step}
        value={size}
        onChange={(e) => onChange(Number(e.target.value))}
        onDoubleClick={() => onChange(TASK_SIZE.normal)}
        className="slider-minimal w-24 max-md:flex-1"
        aria-label="Task size"
        aria-valuetext={`${Math.round(size * 100)}%`}
        data-testid="task-size"
      />
      <Square className="h-4 w-4" aria-hidden />
    </div>
  )
}
