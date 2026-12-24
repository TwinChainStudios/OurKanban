import { useMemo, useState } from 'react'
import { Link, useNavigate } from 'react-router-dom'
import { ArrowUpRight, Columns3, RotateCcw } from 'lucide-react'
import { toast } from 'sonner'
import { getPersonalDetails } from '@api/personalSpaceAPI'
import type { Member } from '@app-types/workgroup'
import { BoardTabs } from '@components/board/BoardTabs'
import { PERSONAL_VIEWS, type BoardView } from '@components/board/boardViews'
import { CalendarView, type CalendarEvent } from '@components/board/CalendarView'
import { Choice } from '@components/board/Choice'
import { DrawerSelect } from '@components/board/drawers/DrawerSelect'
import { TaskFilterBar } from '@components/board/filters/TaskFilterBar'
import { ItemPanel, type ItemChanges } from '@components/board/ItemPanel'
import type { Task } from '@components/board/KanbanView'
import { NewEventPanel } from '@components/board/NewEventPanel'
import { SplitView } from '@components/board/SplitView'
import { TaskSizeSlider } from '@components/board/TaskSizeSlider'
import { TimelineView } from '@components/board/timeline/TimelineView'
import { useBoardViews } from '@components/board/useBoardViews'
import { useItemSelection } from '@components/board/useItemSelection'
import { LaneOrganizer } from '@components/personal/LaneOrganizer'
import { PersonalBoard } from '@components/personal/PersonalBoard'
import { personIdOf, usePersonalSpace, type PersonalSpace } from '@components/personal/usePersonalSpace'
import { TopBar } from '@components/shared/TopBar'
import { Button } from '@components/shared/ui/button'
import { Tabs, TabsContent } from '@components/shared/ui/tabs'
import stompService from '@components/webSockets/StompService'
import type { EventMessage, TaskMessage } from '@components/webSockets/useStomp'
import { useAuth } from '@context/AuthContext'
import { usePhone } from '@hooks/usePhone'
import { addLane, buildBoard, laneTitle, minLanes, renameLane, toLayout, type PersonalBoard as Board } from '@lib/personalLanes'
import { projectTags } from '@lib/projectTags'
import { NO_FILTERS, matchesTaskFilters, type TaskFilters } from '@lib/taskFilters'
import { loadTaskSize, saveTaskSize } from '@lib/taskSize'

/** The user's tasks and events of every project together. Changing one changes it in its project. */
export default function PersonalPage() {
  const navigate = useNavigate()
  const personal = usePersonalSpace()

  if (!personal.space) {
    return (
      <div className="min-h-screen bg-background text-foreground flex flex-col items-center justify-center gap-4 text-center px-6">
        {personal.error ? (
          <>
            <p className="text-destructive font-semibold">{personal.error}</p>
            <Button onClick={() => navigate('/home')} className="bg-primary text-primary-foreground hover:bg-primary/90">
              Back to home
            </Button>
          </>
        ) : (
          'Loading...'
        )}
      </div>
    )
  }
  return <PersonalViews {...personal} space={personal.space} />
}

const SCOPES = [
  { id: 'mine', label: 'My tasks' },
  { id: 'all', label: 'All tasks' },
] as const

const FIELD_CLASS =
  'mt-1 w-full rounded-md border border-border bg-card p-2 text-xs text-foreground-secondary focus:outline-none focus:ring-1 focus:ring-ring'

function send(message: { task: TaskMessage } | { event: EventMessage }): boolean {
  const sent =
    'task' in message ? stompService.sendTaskMessage(message.task) : stompService.sendEventMessage(message.event)
  if (!sent) toast.error('There is no connection with the server. The change was not saved.')
  return sent
}

type Props = Omit<ReturnType<typeof usePersonalSpace>, 'space' | 'error'> & { space: PersonalSpace }

function PersonalViews({ space, saveLayout, moveTask, holdTask }: Props) {
  const { user } = useAuth()
  const { projects, tasks, events, layout, userId } = space
  const { view, split, openView, openSplit } = useBoardViews(PERSONAL_VIEWS)
  const { selectedItemId, selectedItemType, selectItem } = useItemSelection()
  const [filters, setFilters] = useState<TaskFilters>({ ...NO_FILTERS, people: [userId] })
  const [taskSize, setTaskSize] = useState(loadTaskSize)
  const [phoneSlot, setPhoneSlot] = useState<HTMLElement | null>(null)
  const phone = usePhone()
  const [organizing, setOrganizing] = useState(false)
  const [eventDraft, setEventDraft] = useState<{ date: string; projectId: number } | null>(null)

  const tags = useMemo(() => projectTags(projects), [projects])
  const board = useMemo(() => buildBoard(projects, layout), [projects, layout])
  // Everyone once, however many projects they are in.
  const people = useMemo(() => {
    const byId = new Map<number, Member>()
    for (const { members } of projects) {
      for (const m of members) {
        byId.set(personIdOf(m), { id: personIdOf(m), username: m.username, profilePicture: m.profilePicture, placeholder: m.placeholder })
      }
    }
    return [...byId.values()]
  }, [projects])

  const drawers = useMemo(() => projects.flatMap((project) => project.drawers), [projects])
  const drawerNames = useMemo(() => new Map(drawers.map((drawer) => [drawer.id, drawer.name])), [drawers])

  const currentUser: Member = {
    id: userId,
    username: user?.username ?? '',
    profilePicture: user?.profilePicture ?? null,
  }
  const isTaskVisible = (task: Task) => matchesTaskFilters(task, filters)
  const selectedTask = selectedItemType === 'task' ? (tasks.find((t) => t.id === selectedItemId) ?? null) : null
  const selectedEvent = selectedItemType === 'event' ? (events.find((e) => e.id === selectedItemId) ?? null) : null
  const selectedProject = projects.find((project) => project.id === (selectedTask ?? selectedEvent)?.projectId)

  const scope = filters.people.length === 0 ? 'all' : filters.people.join() === String(userId) ? 'mine' : null

  const saveBoard = (next: Board) => saveLayout(toLayout(next))

  function deleteTask(taskId: string) {
    const task = tasks.find((t) => t.id === taskId)
    if (!task) return
    send({ task: { action: 'DELETE', projectId: task.projectId, taskId: Number(taskId) } })
    if (selectedTask?.id === taskId) selectItem(null, null)
  }

  function deleteEvent(eventId: string) {
    const event = events.find((e) => e.id === eventId)
    if (!event) return
    send({ event: { action: 'DELETE', projectId: event.projectId!, eventId: Number(eventId) } })
    if (selectedEvent?.id === eventId) selectItem(null, null)
  }

  function rescheduleTask(task: Task) {
    send({
      task: {
        action: 'UPDATE',
        projectId: task.projectId,
        taskId: Number(task.id),
        dateStart: task.startDate || undefined,
        dateEnd: task.endDate || undefined,
      },
    })
  }

  function rescheduleEvent(event: CalendarEvent) {
    // Not through `send`: it is also called many times a second during a drag.
    stompService.sendEventMessage({
      action: 'MOVE',
      projectId: event.projectId!,
      eventId: Number(event.id),
      date: `${event.startDate}T00:00:00`,
      positionX: event.positionX ?? 0,
      positionY: event.positionY ?? 0,
    })
  }

  function saveItem(changes: ItemChanges) {
    if (selectedEvent) {
      send({
        event: {
          action: 'UPDATE',
          projectId: selectedEvent.projectId!,
          eventId: Number(selectedEvent.id),
          text: changes.title,
          date: `${changes.startDate}T00:00:00`,
        },
      })
    } else if (selectedTask) {
      send({
        task: {
          action: 'UPDATE',
          projectId: selectedTask.projectId,
          taskId: Number(selectedTask.id),
          title: changes.title,
          description: changes.description,
          priority: changes.priority.toUpperCase(),
          // The server knows people by their member id in the project.
          assigneeId: selectedProject?.members.find((m) => personIdOf(m) === changes.assigneeId)?.id,
          dateStart: changes.startDate || undefined,
          dateEnd: changes.endDate || undefined,
        },
      })
    }
  }

  function createEvent(title: string) {
    if (!eventDraft) return
    const { date, projectId } = eventDraft
    if (send({ event: { action: 'CREATE', projectId, text: title, date: `${date}T00:00:00`, type: 'Meeting' } })) {
      setEventDraft(null)
    }
  }

  function filterBar(shown: readonly BoardView[]) {
    const onlyDated = shown.every((v) => v === 'calendar')
    const organizeButtons = shown.includes('kanban') && (
      <>
        {organizing && layout && (
          <Button
            size="sm"
            variant="ghost"
            onClick={() => saveLayout(null)}
            className="h-8 rounded-full text-xs text-muted-foreground hover:bg-accent hover:text-accent-foreground max-md:px-2"
            data-testid="reset-lanes"
          >
            <RotateCcw className="mr-1.5 h-3.5 w-3.5" />
            Default order
          </Button>
        )}
        <Button
          size="sm"
          onClick={() => setOrganizing(!organizing)}
          className={`h-8 rounded-full text-xs ${
            organizing
              ? 'bg-primary text-primary-foreground hover:bg-primary/90'
              : 'border border-border bg-transparent text-foreground-secondary hover:bg-accent hover:text-accent-foreground'
          }`}
          data-testid="organize-lanes"
        >
          {!organizing && <Columns3 className="mr-1.5 h-3.5 w-3.5" />}
          {organizing ? 'Done' : phone ? 'Organize' : 'Organize columns'}
        </Button>
      </>
    )
    return (
      <div className="flex shrink-0 flex-wrap items-start gap-x-3 max-md:justify-between">
        <div className="mb-3">
          <Choice
            label="Show"
            options={SCOPES}
            value={scope}
            onChange={(next) => setFilters({ ...filters, people: next === 'mine' ? [userId] : [] })}
            testId="personal-scope"
          />
        </div>
        <div className="min-w-0">
          <TaskFilterBar
            filters={filters}
            onChange={setFilters}
            items={onlyDated ? tasks.filter((task) => task.startDate || task.endDate) : tasks}
            members={people}
            currentUserId={userId}
            projects={tags}
            phoneSlot={phoneSlot}
          >
            {shown.includes('kanban') && (
              <>
                {!organizing && (
                  <TaskSizeSlider
                    size={taskSize}
                    onChange={(size) => {
                      setTaskSize(size)
                      saveTaskSize(size)
                    }}
                  />
                )}
                {!phone && organizeButtons}
              </>
            )}
          </TaskFilterBar>
        </div>
        {phone && <div className="flex items-center">{organizeButtons}</div>}
      </div>
    )
  }

  function renderView(shown: BoardView) {
    switch (shown) {
      case 'kanban':
        return organizing ? (
          <LaneOrganizer board={board} minLanes={minLanes(projects)} projects={tags} onChange={saveBoard} />
        ) : (
          <PersonalBoard
            lanes={board.lanes}
            tasks={tasks}
            isTaskVisible={isTaskVisible}
            projects={tags}
            drawerNames={drawerNames}
            taskSize={taskSize}
            currentUser={currentUser}
            selectedTaskId={selectedTask?.id ?? null}
            onSelectTask={(id) => selectItem(id, 'task')}
            onHoldTask={holdTask}
            onMoveTask={moveTask}
            onRenameLane={(index, name) => saveBoard(renameLane(board, index, name))}
            onAddLane={() => saveBoard(addLane(board))}
          />
        )
      case 'calendar':
        return (
          <CalendarView
            // As on the projects' own boards, where every member can change everything.
            canModifyAll
            projects={tags}
            tasks={tasks.filter(isTaskVisible)}
            events={visibleEvents}
            currentUser={currentUser}
            selectedItemId={selectedItemId}
            selectedItemType={selectedItemType}
            onSelectItem={selectItem}
            onDeleteTask={deleteTask}
            onDeleteEvent={deleteEvent}
            onUpdateTask={rescheduleTask}
            onUpdateEvent={rescheduleEvent}
            onCreateEvent={(date) => {
              setEventDraft({ date, projectId: eventDraft?.projectId ?? filters.projects[0] ?? projects[0].id })
              selectItem(null, null)
            }}
          />
        )
      case 'timeline':
        return (
          <TimelineView
            loadDetails={getPersonalDetails}
            projects={tags}
            tasks={tasks}
            isTaskVisible={isTaskVisible}
            events={visibleEvents}
            steps={[
              ...board.lanes.map((lane, i) => ({
                id: i,
                name: laneTitle(lane, i),
                columnIds: lane.columns.map((column) => column.id),
              })),
              { id: -1, name: 'Not on the board', columnIds: board.hidden.map((column) => column.id) },
            ]}
            drawers={drawers}
            members={people}
            selectedItemId={selectedItemId}
            selectedItemType={selectedItemType}
            onSelectItem={selectItem}
          />
        )
      case 'blackboard':
        return null
    }
  }

  // Events have no assignee or priority, so only the project filter applies to them.
  const visibleEvents = events.filter((event) => matchesTaskFilters(event, { ...NO_FILTERS, projects: filters.projects }))
  const panelClass = view === 'split' ? 'max-xl:absolute max-xl:inset-y-0 max-xl:right-0 max-xl:z-50 max-xl:shadow-xl' : ''

  return (
    <div className="relative flex min-h-screen flex-col bg-background text-foreground max-md:h-[var(--app-height,100dvh)] max-md:min-h-0">
      <TopBar title="Personal space" slotRef={setPhoneSlot} />

      <div className="mx-auto flex w-full max-w-[1800px] flex-1 flex-col overflow-clip px-6 py-6 md:px-10 max-md:min-h-0 max-md:px-0 max-md:pb-[var(--phone-nav)] max-md:pt-3">
        <Tabs value={view} onValueChange={openView} className="flex flex-1 flex-col overflow-clip max-md:min-h-0">
          <div className="mb-6 flex shrink-0 flex-col gap-4 max-md:contents sm:flex-row sm:items-center sm:justify-between">
            <div className="max-md:hidden">
              <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">
                {projects.length} {projects.length === 1 ? 'project' : 'projects'}
              </p>
              <h1 className="font-heading text-3xl font-light tracking-tighter text-foreground sm:text-4xl">
                Personal space
              </h1>
            </div>
            <BoardTabs views={PERSONAL_VIEWS} />
          </div>

          {projects.length === 0 ? (
            <div className="rounded-xl border border-border bg-card/40 p-12 text-center text-muted-foreground">
              Your tasks will show up here once you are in a project.{' '}
              <Link to="/home" className="text-foreground underline underline-offset-4">
                Go to your projects
              </Link>
            </div>
          ) : (
            <div className="relative flex min-h-0 flex-1 gap-6 overflow-clip">
              <div className="flex min-w-0 flex-1 flex-col overflow-clip max-md:px-4">
                {PERSONAL_VIEWS.map(({ id }) => (
                  <TabsContent key={id} value={id} className="m-0 flex min-h-0 flex-1 flex-col data-[state=inactive]:hidden">
                    {filterBar([id])}
                    {renderView(id)}
                  </TabsContent>
                ))}
                <TabsContent value="split" className="m-0 flex min-h-0 flex-1 flex-col data-[state=inactive]:hidden">
                  {filterBar(split)}
                  <SplitView views={PERSONAL_VIEWS} pair={split} onPairChange={openSplit} renderView={renderView} />
                </TabsContent>
              </div>

              {eventDraft && !selectedTask && !selectedEvent && (
                <NewEventPanel
                  date={eventDraft.date}
                  onDateChange={(date) => setEventDraft({ ...eventDraft, date })}
                  onCreate={createEvent}
                  onClose={() => setEventDraft(null)}
                  className={panelClass}
                >
                  <label className="block text-xs font-medium text-muted-foreground">
                    Project
                    <select
                      value={eventDraft.projectId}
                      onChange={(e) => setEventDraft({ ...eventDraft, projectId: Number(e.target.value) })}
                      className={FIELD_CLASS}
                      data-testid="event-project"
                    >
                      {projects.map((project) => (
                        <option key={project.id} value={project.id}>
                          {project.name}
                        </option>
                      ))}
                    </select>
                  </label>
                </NewEventPanel>
              )}

              {(selectedTask || selectedEvent) && selectedProject && (
                <ItemPanel
                  task={selectedTask}
                  event={selectedEvent}
                  members={people.filter((person) => selectedProject.members.some((m) => personIdOf(m) === person.id))}
                  currentUserId={userId}
                  canModify
                  onSave={saveItem}
                  onDelete={() => (selectedTask ? deleteTask(selectedTask.id) : selectedEvent && deleteEvent(selectedEvent.id))}
                  onClose={() => selectItem(null, null)}
                  className={panelClass}
                >
                  <div className="mt-4 space-y-3 text-xs">
                    <Link
                      to={`/board/${selectedProject.id}`}
                      className="flex w-fit max-w-full items-center gap-1.5 font-medium text-foreground-secondary hover:underline"
                      title={`Open ${selectedProject.name} (${selectedProject.workGroupName})`}
                    >
                      <span className="h-2 w-2 shrink-0 rounded-full" style={{ background: tags.get(selectedProject.id)?.color }} />
                      <span className="truncate">{selectedProject.name}</span>
                      <ArrowUpRight className="h-3.5 w-3.5 shrink-0" />
                    </Link>
                    {selectedTask && (
                      <label className="block font-medium text-muted-foreground">
                        Column in the project
                        <select
                          value={selectedTask.columnId}
                          onChange={(e) => moveTask(selectedTask, Number(e.target.value))}
                          className={FIELD_CLASS}
                          data-testid="task-column"
                        >
                          {selectedProject.columns.map((column) => (
                            <option key={column.id} value={column.id}>
                              {column.name}
                            </option>
                          ))}
                        </select>
                      </label>
                    )}
                    {selectedTask && selectedProject.drawers.length > 0 && (
                      <DrawerSelect
                        drawers={selectedProject.drawers}
                        value={selectedTask.drawerId ?? null}
                        onChange={(drawerId) =>
                          send({
                            task: { action: 'DRAWER', projectId: selectedProject.id, taskId: Number(selectedTask.id), drawerId },
                          })
                        }
                      />
                    )}
                  </div>
                </ItemPanel>
              )}
            </div>
          )}
        </Tabs>
      </div>
    </div>
  )
}
