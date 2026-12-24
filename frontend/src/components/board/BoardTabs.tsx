import { Columns } from 'lucide-react'
import { TabsList, TabsTrigger } from '@components/shared/ui/tabs'
import type { BoardViewInfo } from './boardViews'

const TAB_CLASS =
  'group px-2 text-muted-foreground sm:px-3 data-[state=active]:bg-primary data-[state=active]:text-primary-foreground ' +
  'max-md:h-full max-md:flex-col max-md:gap-0.5 max-md:px-0 max-md:py-0 max-md:text-[11px] max-md:shadow-none max-md:data-[state=active]:bg-transparent max-md:data-[state=active]:text-foreground max-md:data-[state=active]:shadow-none'

/** One tab for each view, and one to see two of them at once. At the bottom of the screen on phones. Goes inside Tabs. */
export function BoardTabs({ views }: { views: readonly BoardViewInfo[] }) {
  return (
    <TabsList
      className="border border-border bg-card/60 max-md:fixed max-md:inset-x-0 max-md:bottom-0 max-md:z-40 max-md:grid max-md:h-[var(--phone-nav)] max-md:auto-cols-fr max-md:grid-flow-col max-md:rounded-none max-md:border-x-0 max-md:border-b-0 max-md:bg-background/90 max-md:p-0 max-md:backdrop-blur-xl"
      data-testid="board-tabs"
      data-part="tabs"
    >
      {views.map(({ id, label, icon: Icon }) => (
        <TabsTrigger key={id} value={id} className={TAB_CLASS}>
          <span className="mr-2 hidden sm:block max-md:mr-0 max-md:flex max-md:h-7 max-md:w-14 max-md:items-center max-md:justify-center max-md:rounded-full max-md:transition-colors max-md:group-data-[state=active]:bg-primary max-md:group-data-[state=active]:text-primary-foreground">
            <Icon className="h-4 w-4 max-md:h-[18px] max-md:w-[18px]" />
          </span>
          {label}
        </TabsTrigger>
      ))}
      {/* Phones have no room for two views side by side. */}
      <TabsTrigger value="split" className={`${TAB_CLASS} hidden md:inline-flex`}>
        <Columns className="mr-2 h-4 w-4" /> Split View
      </TabsTrigger>
    </TabsList>
  )
}
