import { Columns } from 'lucide-react'
import { TabsList, TabsTrigger } from '@components/shared/ui/tabs'
import type { BoardViewInfo } from './boardViews'

const TAB_CLASS =
  'px-2 text-muted-foreground sm:px-3 data-[state=active]:bg-primary data-[state=active]:text-primary-foreground'

/** One tab for each view, and one to see two of them at once. Goes inside Tabs. */
export function BoardTabs({ views }: { views: readonly BoardViewInfo[] }) {
  return (
    <TabsList className="bg-card/60 border border-border" data-testid="board-tabs" data-part="tabs">
      {views.map(({ id, label, icon: Icon }) => (
        <TabsTrigger key={id} value={id} className={TAB_CLASS}>
          <Icon className="mr-2 hidden h-4 w-4 sm:block" /> {label}
        </TabsTrigger>
      ))}
      {/* Phones have no room for two views side by side. */}
      <TabsTrigger value="split" className={`${TAB_CLASS} hidden md:inline-flex`}>
        <Columns className="mr-2 h-4 w-4" /> Split View
      </TabsTrigger>
    </TabsList>
  )
}
