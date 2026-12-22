interface PriorityStyle {
  /** Small dot. */
  dot: string
  /** Thick left edge of a board card. */
  edge: string
  /** Tinted box with readable text, for chips, selected buttons and calendar bars. */
  soft: string
}

const STYLES: Record<string, PriorityStyle> = {
  critical: {
    dot: 'bg-priority-critical',
    edge: 'border-l-4 border-l-priority-critical',
    soft: 'border-priority-critical/60 bg-priority-critical/15 text-priority-critical-text',
  },
  high: {
    dot: 'bg-priority-high',
    edge: 'border-l-4 border-l-priority-high',
    soft: 'border-priority-high/60 bg-priority-high/15 text-priority-high-text',
  },
  medium: {
    dot: 'bg-priority-medium',
    edge: 'border-l-4 border-l-priority-medium',
    soft: 'border-priority-medium/60 bg-priority-medium/15 text-priority-medium-text',
  },
  low: {
    dot: 'bg-priority-low',
    edge: 'border-l-4 border-l-priority-low',
    soft: 'border-priority-low/60 bg-priority-low/15 text-priority-low-text',
  },
}

/** Theme-aware classes for a priority. The colours are defined in index.css. */
export function priorityStyle(priority?: string): PriorityStyle {
  return STYLES[priority ?? ''] ?? STYLES.low
}
