import { useEffect, useState, useRef, useCallback } from 'react'
import { useParams, useNavigate } from 'react-router-dom'
import { getProjectDetails } from '@api/homeManagement/projectAPI'
import { getColumns, reorderColumns } from '@api/board/columnAPI'
import { getEvents } from '@api/board/eventAPI'
import { getMe } from '@/api/account/authAPI'
import { useStomp, type EventDto, type TaskDto } from '../components/webSockets/useStomp'

import type { Member, ProjectDetails } from '@app-types/workgroup'
import type { BoardColumn } from '@app-types/board'
import { TopBar } from '@components/shared/TopBar'
import { Button } from '@components/shared/ui/button'
import { Tabs, TabsContent } from '@components/shared/ui/tabs'
import { KanbanView, type Task } from '@components/board/KanbanView'
import { TaskFilterBar } from '@components/board/filters/TaskFilterBar'
import { NO_FILTERS, matchesTaskFilters, type TaskFilters } from '@lib/taskFilters'
import { TaskSizeSlider } from '@components/board/TaskSizeSlider'
import { loadTaskSize, saveTaskSize } from '@lib/taskSize'
import { BlackboardView } from '@components/board/blackboard/BlackboardView'
import { CalendarView, type CalendarEvent } from '@components/board/CalendarView'
import { TimelineView } from '@components/board/timeline/TimelineView'
import { SplitView } from '@components/board/SplitView'
import { ItemPanel, type ItemChanges } from '@components/board/ItemPanel'
import { NewEventPanel } from '@components/board/NewEventPanel'
import { applyEventMessage, applyTaskMessage, eventFromDto, taskFromDto } from '@lib/boardItems'
import { getTimelineDetails } from '@api/board/timelineAPI'
import { BoardTabs } from '@components/board/BoardTabs'
import { useBoardViews } from '@components/board/useBoardViews'
import { useItemSelection } from '@components/board/useItemSelection'
import { BOARD_VIEWS, type BoardView } from '@components/board/boardViews'
import { ProjectThemes } from '@components/themes/ProjectThemes'
import { AlertTriangle } from 'lucide-react'
import type { ProjectMember } from '@/types/projectMember'
import { useAuth } from '@context/AuthContext'
import stompService from '@/components/webSockets/StompService'
import { toast } from 'sonner'

if (typeof window !== 'undefined' && !(window as any).global) {
  ;(window as any).global = window
}

export default function BoardPage() {
  const { id } = useParams()
  const navigate = useNavigate()
  const projectId = Number(id) || 0
  const { token } = useAuth()

  const [project, setProject] = useState<ProjectDetails | null>(null)
  const [columns, setColumns] = useState<BoardColumn[]>([])
  const [groupMembers, setGroupMembers] = useState<Member[]>([])
  const [tasks, setTasks] = useState<Task[]>([])
  const [taskSize, setTaskSize] = useState(loadTaskSize)
  // Kept here, not in a view, so that every view can share the same filters.
  const [filters, setFilters] = useState<TaskFilters>(NO_FILTERS)
  const [events, setEvents] = useState<CalendarEvent[]>([])
  const { selectedItemId, selectedItemType, selectItem } = useItemSelection()
  const [error, setError] = useState<string | null>(null)
  const [loading, setLoading] = useState<boolean>(true)
  const [currentUser, setCurrentUser] = useState<ProjectMember | null>(null)

  const [errorMessage, setErrorMessage] = useState<string | null>(null)
  const errorBoxRef = useRef<HTMLDivElement>(null)

  const [eventDraftDate, setEventDraftDate] = useState<string | null>(null)

  const {
    sendEventMessage,
    sendTaskMessage,
    subscribeEventMessages,
    subscribeTaskMessages,
    subscribeErrors,
  } = useStomp()

  useEffect(() => {
    if (!token) return
    stompService.connect(token, projectId)
    return () => {
      stompService.disconnect()
    }
  }, [token, projectId])

  const selectedTask = selectedItemType === 'task' ? tasks.find((t) => t.id === selectedItemId) || null : null
  const selectedEvent = selectedItemType === 'event' ? events.find((e) => e.id === selectedItemId) || null : null
  const { view, split, openView, openSplit } = useBoardViews(BOARD_VIEWS)

  // Where the open tab can put its own controls, next to the tabs.
  const [headerSlot, setHeaderSlot] = useState<HTMLElement | null>(null)
  const mainBoardRef = useRef<HTMLDivElement>(null)

  useEffect(() => {
    const unsubscribe = subscribeErrors((msg: string) => {
      setErrorMessage(msg || 'Error del servidor')
      toast.error(msg || 'El servidor rechazó la acción.')
      void loadData()
    })
    return () => {
      if (typeof unsubscribe === 'function') unsubscribe()
    }
  }, [subscribeErrors])

  useEffect(() => {
    function handlePointerDownOutside(e: PointerEvent) {
      if (!errorMessage) return
      if (errorBoxRef.current && !errorBoxRef.current.contains(e.target as Node)) {
        setErrorMessage(null)
      }
    }
    window.addEventListener('pointerdown', handlePointerDownOutside)
    return () => window.removeEventListener('pointerdown', handlePointerDownOutside)
  }, [errorMessage])

  const handleWebSocketEventMessage = useCallback((rawDto: EventDto) => {
    if (!rawDto || rawDto.id == null) return
    setEvents((previous) => applyEventMessage(previous, rawDto))
    setEventDraftDate(null)
  }, [])

  const handleWebSocketTaskMessage = useCallback((rawDto: TaskDto) => {
    if (!rawDto || rawDto.id == null) return
    setTasks((prev) => applyTaskMessage(prev, rawDto))
  }, [])

  // Columns added, moved, renamed or deleted by anyone. Their tasks have their own messages.
  useEffect(
    () =>
      stompService.subscribeColumns((list) =>
        setColumns((prev) => list.map((col) => ({ ...prev.find((c) => c.id === col.id), ...col })))
      ),
    []
  )

  async function handleReorderColumns(ids: number[]) {
    const place = (col: BoardColumn) => (ids.includes(col.id) ? ids.indexOf(col.id) : ids.length)
    setColumns((prev) => [...prev].sort((a, b) => place(a) - place(b)).map((col, position) => ({ ...col, position })))
    try {
      await reorderColumns(projectId, ids)
    } catch (err) {
      toast.error(err instanceof Error ? err.message : 'Failed to save the column order')
      void loadData()
    }
  }

  const loadDetails = useCallback(() => getTimelineDetails(projectId), [projectId])

  async function loadData() {
    setLoading(true)
    setError(null)
    try {
      const [projData, colsData, meData, eventsData] = await Promise.all([
        getProjectDetails(projectId).catch(() => null),
        getColumns(projectId).catch(() => []),
        getMe().catch(() => null),
        getEvents(projectId).catch(() => []),
      ])

      if (!projData) {
        throw new Error('No se pudo cargar la información de este proyecto.')
      }

      setProject(projData)

      const colsList: BoardColumn[] = Array.isArray(colsData) ? colsData : []
      setColumns(colsList)

      setTasks(
        colsList.flatMap((col) =>
          (col.tasks ?? []).filter((t) => t?.id != null).map((t) => taskFromDto({ ...t, columnId: t.columnId ?? col.id })),
        ),
      )

      setEvents((Array.isArray(eventsData) ? eventsData : []).map(eventFromDto))

      //const userGroupsList = Array.isArray(userGroups) ? userGroups : []
      //const currentGroup = userGroupsList.find((g) => g && g.id === projData.workGroupId)
      const members = projData.members || []
      setGroupMembers(members)

      const currentMember = meData ? members.find((me: { username: any }) => me.username === meData.username) : null

      setCurrentUser({
        id: currentMember?.id || 0,
        userId: currentMember?.id || 0,
        username: meData?.username || 'Usuario',
        displayName: meData?.username || 'Usuario',
        profilePicture: meData?.profilePicture || null,
      })
    } catch (err: any) {
      console.error('Error al cargar datos del proyecto:', err)
      setError(err?.message || 'Could not load project')
    } finally {
      setLoading(false)
    }
  }

  useEffect(() => {
    if (projectId) {
      loadData()
    } else {
      setError('ID de proyecto no válido')
      setLoading(false)
    }
  }, [projectId])

  useEffect(() => {
    const unsubscribe = subscribeTaskMessages(handleWebSocketTaskMessage)
    return () => {
      if (typeof unsubscribe === 'function') unsubscribe()
    }
  }, [subscribeTaskMessages, handleWebSocketTaskMessage])

  useEffect(() => {
    const unsubscribe = subscribeEventMessages(handleWebSocketEventMessage)
    return () => {
      if (typeof unsubscribe === 'function') unsubscribe()
    }
  }, [subscribeEventMessages, handleWebSocketEventMessage])

  function handleCreateEvent(title: string) {
    if (!eventDraftDate) return
    sendEventMessage({
      action: 'CREATE',
      projectId,
      text: title,
      date: `${eventDraftDate}T00:00:00`,
      type: 'Meeting',
    })
  }

  function handleCreateTask(
    columnId: number,
    taskData: Omit<Task, 'id' | 'columnId' | 'author'>
  ) {
    sendTaskMessage({
      action: 'CREATE',
      projectId: projectId,
      columnId: columnId,
      title: taskData.title,
      description: taskData.description,
      priority: taskData.priority.toUpperCase(),
      assigneeId: taskData.assignee?.id,
      dateStart: taskData.startDate || undefined,
      dateEnd: taskData.endDate || undefined,
    })
  }

  function handleMoveTask(
    taskId: string,
    newColumnId: number,
    positionX: number,
    positionY: number
  ): boolean {
    return sendTaskMessage({
      action: 'MOVE',
      projectId,
      taskId: Number(taskId),
      columnId: newColumnId,
      positionX,
      positionY,
    })
  }

  function handleDeleteTask(taskId: string) {
    sendTaskMessage({
      action: 'DELETE',
      projectId,
      taskId: Number(taskId),
    })
    if (selectedItemId === taskId && selectedItemType === 'task') {
      selectItem(null, null)
    }
  }

  function handleDeleteEvent(eventId: string) {
    sendEventMessage({
      action: 'DELETE',
      projectId,
      eventId: Number(eventId),
    })
    if (selectedItemId === eventId && selectedItemType === 'event') {
      selectItem(null, null)
    }
  }

  function handleUpdateCalendarTask(updatedTask: Task) {
    sendTaskMessage({
      action: 'UPDATE',
      projectId,
      taskId: Number(updatedTask.id),
      columnId: updatedTask.columnId,
      dateStart: updatedTask.startDate || undefined,
      dateEnd: updatedTask.endDate || undefined,
    })
  }

  function handleUpdateCalendarEvent(updatedEvent: CalendarEvent) {
    sendEventMessage({
      action: 'MOVE',
      projectId,
      eventId: Number(updatedEvent.id),
      date: `${updatedEvent.startDate}T00:00:00`,
      positionX: updatedEvent.positionX ?? 0,
      positionY: updatedEvent.positionY ?? 0,
    })
  }

  function handleSaveEdit(changes: ItemChanges) {
    if (selectedEvent) {
      sendEventMessage({
        action: 'UPDATE',
        projectId,
        eventId: Number(selectedEvent.id),
        text: changes.title,
        date: `${changes.startDate}T00:00:00`,
      })
    } else if (selectedTask) {
      sendTaskMessage({
        action: 'UPDATE',
        projectId,
        taskId: Number(selectedTask.id),
        columnId: selectedTask.columnId,
        title: changes.title,
        description: changes.description,
        priority: changes.priority.toUpperCase(),
        assigneeId: changes.assigneeId,
        dateStart: changes.startDate || undefined,
        dateEnd: changes.endDate || undefined,
      })
    }
  }

  if (error) {
    return (
      <div className="min-h-screen bg-background text-foreground flex flex-col items-center justify-center gap-4 text-center px-6">
        <p className="text-destructive font-semibold">{error}</p>
        <Button onClick={() => navigate('/home')} className="bg-primary text-primary-foreground hover:bg-primary/90">
          Back to home
        </Button>
      </div>
    )
  }

  if (loading || !project || !currentUser) {
    return (
      <div className="min-h-screen bg-background text-foreground flex items-center justify-center">
        Loading...
      </div>
    )
  }

  const currentUserAsMember: Member = {
    id: currentUser.id,
    username: currentUser.username,
    profilePicture: currentUser.profilePicture,
  }

  const canModifySelected =
    project.isLeader ||
    selectedTask?.author.id === currentUser.id ||
    selectedEvent?.author.id === currentUser.id

  /** The filters for the views on screen, with the size of the tasks if the board is one of them. */
  function filterBar(shown: readonly BoardView[]) {
    // On its own, the calendar only has the tasks with dates.
    const onlyDated = shown.every((v) => v === 'calendar')
    return (
      <TaskFilterBar
        filters={filters}
        onChange={setFilters}
        items={onlyDated ? tasks.filter((task) => task.startDate || task.endDate) : tasks}
        members={groupMembers}
        currentUserId={currentUserAsMember.id}
      >
        {shown.includes('kanban') && (
          <TaskSizeSlider
            size={taskSize}
            onChange={(size) => {
              setTaskSize(size)
              saveTaskSize(size)
            }}
          />
        )}
      </TaskFilterBar>
    )
  }

  function renderView(shown: BoardView, slot: HTMLElement | null) {
    switch (shown) {
      case 'kanban':
        return (
          <KanbanView
            project={project!}
            columns={columns}
            tasks={tasks}
            isTaskVisible={(task) => matchesTaskFilters(task, filters)}
            taskSize={taskSize}
            currentUser={currentUserAsMember}
            groupMembers={groupMembers}
            selectedTaskId={selectedItemType === 'task' ? selectedItemId : null}
            onSelectTaskId={(id) => selectItem(id, 'task')}
            onTasksChange={setTasks}
            onColumnsChanged={loadData}
            onReorderColumns={handleReorderColumns}
            onCreateTask={handleCreateTask}
            onMoveTask={handleMoveTask}
          />
        )
      case 'calendar':
        // Events have no assignee or priority, so the filters leave them alone.
        return (
          <CalendarView
            canModifyAll={project!.isLeader}
            tasks={tasks.filter((task) => matchesTaskFilters(task, filters))}
            events={events}
            currentUser={currentUserAsMember}
            selectedItemId={selectedItemId}
            selectedItemType={selectedItemType}
            onSelectItem={selectItem}
            onDeleteTask={handleDeleteTask}
            onDeleteEvent={handleDeleteEvent}
            onUpdateTask={handleUpdateCalendarTask}
            onUpdateEvent={handleUpdateCalendarEvent}
            onCreateEvent={(date) => {
              setEventDraftDate(date)
              selectItem(null, null)
            }}
          />
        )
      case 'timeline':
        return (
          <TimelineView
            loadDetails={loadDetails}
            tasks={tasks}
            isTaskVisible={(task) => matchesTaskFilters(task, filters)}
            events={events}
            steps={columns}
            members={groupMembers}
            selectedItemId={selectedItemId}
            selectedItemType={selectedItemType}
            onSelectItem={selectItem}
          />
        )
      case 'blackboard':
        return (
          <BlackboardView
            project={project!}
            currentUser={currentUserAsMember}
            headerSlot={slot}
            inPane={view === 'split'}
          />
        )
    }
  }

  // Two views leave little room, so the info panel covers part of them unless the screen is very wide.
  const panelClass = view === 'split' ? 'max-xl:absolute max-xl:inset-y-0 max-xl:right-0 max-xl:z-50 max-xl:shadow-xl' : ''

  return (
    <div className="flex min-h-screen flex-col bg-background text-foreground relative" data-part="page">
      <TopBar />

      <div ref={mainBoardRef} className="flex flex-1 flex-col mx-auto w-full max-w-[1800px] px-6 py-6 md:px-10 overflow-clip" data-part="main">
        <Tabs value={view} onValueChange={openView} className="flex flex-1 flex-col overflow-clip">
          <div className="flex flex-col gap-4 sm:flex-row sm:items-center sm:justify-between shrink-0 mb-6" data-part="project-header">
            <div>
              <p className="text-[10px] font-semibold uppercase tracking-[0.2em] text-muted-foreground">Project</p>
              <h1 className="font-heading text-3xl font-light tracking-tighter text-foreground sm:text-4xl" data-part="project-title">
                {project.name}
              </h1>
            </div>

            <div className="flex flex-wrap items-center gap-3">
              <div ref={setHeaderSlot} className="contents" />
              <BoardTabs views={BOARD_VIEWS} />
              <ProjectThemes projectId={projectId} view={view} tasks={tasks} events={events} columns={columns} />
            </div>
          </div>

          <div className="relative flex flex-1 gap-6 overflow-clip min-h-0">
            <div className="flex-1 flex flex-col min-w-0 overflow-clip">
              {BOARD_VIEWS.map(({ id }) => (
                <TabsContent key={id} value={id} className="m-0 flex-1 flex flex-col min-h-0 data-[state=inactive]:hidden">
                  {id !== 'blackboard' && filterBar([id])}
                  {renderView(id, headerSlot)}
                </TabsContent>
              ))}
              <TabsContent value="split" className="m-0 flex-1 flex flex-col min-h-0 data-[state=inactive]:hidden">
                {/* One set of filters for both sides, since they share them. */}
                {filterBar(split)}
                <SplitView views={BOARD_VIEWS} pair={split} onPairChange={openSplit} renderView={renderView} />
              </TabsContent>
            </div>
            
            {eventDraftDate !== null && !selectedTask && !selectedEvent && (
              <NewEventPanel
                date={eventDraftDate}
                onDateChange={setEventDraftDate}
                onCreate={handleCreateEvent}
                onClose={() => setEventDraftDate(null)}
                className={panelClass}
              />
            )}

            {(selectedTask || selectedEvent) && (
              <ItemPanel
                task={selectedTask}
                event={selectedEvent}
                members={groupMembers}
                currentUserId={currentUser.id}
                canModify={canModifySelected}
                onSave={handleSaveEdit}
                onDelete={() =>
                  selectedTask ? handleDeleteTask(selectedTask.id) : selectedEvent && handleDeleteEvent(selectedEvent.id)
                }
                onClose={() => selectItem(null, null)}
                className={panelClass}
              />
            )}
          </div>
        </Tabs>
      </div>

      {errorMessage && (
        <div className="fixed inset-0 z-[9999] flex items-center justify-center p-4 bg-black/40 backdrop-blur-[2px]">
          <div
            ref={errorBoxRef}
            className="w-full max-w-sm rounded-xl border border-destructive/50 bg-popover p-5 shadow-2xl shadow-black/80 ring-1 ring-destructive/30 animate-in fade-in zoom-in-95 duration-150"
          >
            <div className="flex items-start gap-3">
              <div className="rounded-full bg-destructive/15 p-2 text-destructive shrink-0 border border-destructive/40">
                <AlertTriangle className="h-5 w-5" />
              </div>
              <div className="flex-1 min-w-0">
                <p className="font-bold text-sm text-foreground tracking-wide">
                  NO SE PUEDE EDITAR:
                </p>
                <p className="mt-1 text-xs text-destructive break-words leading-relaxed">
                  {errorMessage}
                </p>
              </div>
            </div>

            <div className="mt-4 flex justify-end">
              <Button
                size="sm"
                onClick={() => setErrorMessage(null)}
                className="bg-destructive text-destructive-foreground hover:bg-destructive/90 px-4 py-1 text-xs font-semibold rounded-md transition"
              >
                OK
              </Button>
            </div>
          </div>
        </div>
      )}
    </div>
  )
}