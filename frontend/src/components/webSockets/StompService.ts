import type { EventDto, EventMessage, TaskDto, TaskMessage } from "@/components/webSockets/useStomp";
import type { BlackboardLiveMessage, BlackboardUpdate } from "@/types/blackboard";
import type { BoardColumn } from "@/types/board";
import { getMe } from "@/api/account/authAPI";
import { TOKEN_STORAGE_KEY } from "@/constants";
import { Client } from "@stomp/stompjs";
import SockJS from "sockjs-client";

export type TaskListener = (message: TaskDto) => void;
/** The complete list in order, without tasks. */
export type ColumnsListener = (columns: BoardColumn[]) => void;
export type EventListener = (message: EventDto) => void;
export type BlackboardUpdateListener = (message: BlackboardUpdate) => void;
export type BlackboardLiveListener = (message: BlackboardLiveMessage) => void;
export type ErrorListener = (errorMessage: string) => void;

class StompService {
    private client: Client | null = null;
    private connected = false;
    private activeProjectId: number | null = null;
    private connectionListeners = new Set<(connected: boolean) => void>();
    private taskListeners = new Set<TaskListener>();
    private columnsListeners = new Set<ColumnsListener>();
    private eventListeners = new Set<EventListener>();
    private blackboardUpdateListeners = new Set<BlackboardUpdateListener>();
    private blackboardLiveListeners = new Set<BlackboardLiveListener>();
    private errorListeners = new Set<ErrorListener>();

    connect(token?: string | null, projectId?: number) {
        const resolvedToken = token ?? localStorage.getItem(TOKEN_STORAGE_KEY);

        if (!resolvedToken) {
            return;
        }

        const subscriptionProjectId = Number(projectId) || null;

        if (this.client?.active && this.activeProjectId === subscriptionProjectId) {
            return;
        }

        if (this.client) {
            this.disconnect();
        }

        const BACKEND_WS_URL = import.meta.env.VITE_WS_URL || "/ws";

        this.client = new Client({
            webSocketFactory: () => new SockJS(BACKEND_WS_URL),
            connectHeaders: {
                Authorization: `Bearer ${resolvedToken}`,
            },
            reconnectDelay: 5000,

            onConnect: () => {
                this.connected = true;
                this.activeProjectId = subscriptionProjectId;
                this.notifyConnection();

                if (subscriptionProjectId !== null) {
                    this.client?.subscribe(`/topic/projects/${subscriptionProjectId}/tasks`, (msg) => {
                        const dto = JSON.parse(msg.body);
                        this.taskListeners.forEach((listener) => listener(dto));
                    });

                    this.client?.subscribe(`/topic/projects/${subscriptionProjectId}/columns`, (msg) => {
                        const columns = JSON.parse(msg.body);
                        this.columnsListeners.forEach((listener) => listener(columns));
                    });

                    this.client?.subscribe(`/topic/projects/${subscriptionProjectId}/events`, (msg) => {
                        const dto = JSON.parse(msg.body);
                        this.eventListeners.forEach((listener) => listener(dto));
                    });

                    this.client?.subscribe(`/topic/projects/${subscriptionProjectId}/blackboards`, (msg) => {
                        const update = JSON.parse(msg.body);
                        this.blackboardUpdateListeners.forEach((listener) => listener(update));
                    });

                    this.client?.subscribe(`/topic/projects/${subscriptionProjectId}/blackboards/live`, (msg) => {
                        const message = JSON.parse(msg.body);
                        this.blackboardLiveListeners.forEach((listener) => listener(message));
                    });

                    this.client?.subscribe("/user/queue/errors", (msg) => {
                        // The server sends a plain-text message; fall back to JSON just in case.
                        let errorMessage = msg.body || "El servidor rechazó la acción.";
                        try {
                            const parsed = JSON.parse(msg.body);
                            if (typeof parsed === "string") errorMessage = parsed;
                            else if (parsed?.message) errorMessage = parsed.message;
                        } catch {
                            // not JSON: keep the plain text
                        }
                        this.errorListeners.forEach((listener) => listener(errorMessage));
                    });
                }
                

                console.log("Connected to STOMP server");
            },

            // Also fires when the server goes away. The client keeps retrying; listeners
            // reload what they missed once the connection is back.
            onWebSocketClose: () => {
                if (!this.connected) return;
                this.connected = false;
                this.notifyConnection();
            },

            // The server refused a frame, for example because the session expired while the
            // tab was open. Any REST call then ends the session properly (see client.ts)
            // instead of retrying with a dead token forever.
            onStompError: () => {
                void getMe().catch(() => {});
            },

            onDisconnect: () => {
                this.connected = false;
                this.activeProjectId = null;
                this.notifyConnection();
                console.log("Disconnected from STOMP server");
            },
        });

        this.client.activate();
    }

    disconnect() {
        this.client?.deactivate();
        this.client = null;
        this.connected = false;
        this.activeProjectId = null;
        this.notifyConnection();
    }

    sendTaskMessage(message: TaskMessage): boolean {
        return this.sendBoardMessage("Task", message);
        
    }

    sendEventMessage(message: EventMessage): boolean {
        return this.sendBoardMessage("Event", message);
    }

    private sendBoardMessage(type: "Task" | "Event", data: TaskMessage | EventMessage): boolean {
        if (!this.client?.connected) {
            console.warn(`No STOMP connection available to send ${type.toLowerCase()} message`);
            return false;
        }

        try {
            this.client.publish({
                destination: "/app/board",
                body: JSON.stringify({
                    type,
                    data,
                }),
            });
            return true;
        } catch (err) {
            console.error(`Failed to publish ${type.toLowerCase()} message:`, err);
            return false;
        }
    }

    subscribeTask(listener: TaskListener) {
        this.taskListeners.add(listener);

        return () => {
            this.taskListeners.delete(listener);
        };
    }

    subscribeColumns(listener: ColumnsListener) {
        this.columnsListeners.add(listener);
        return () => {
            this.columnsListeners.delete(listener);
        };
    }

    subscribeEvent(listener: EventListener) {
        this.eventListeners.add(listener);
        return () => {
            this.eventListeners.delete(listener);
        };
    }

    /** Fire and forget: live activity is dropped while offline. */
    sendBlackboardLive(message: BlackboardLiveMessage) {
        if (!this.client?.connected) return;
        this.client.publish({ destination: "/app/blackboard", body: JSON.stringify(message) });
    }

    subscribeBlackboardUpdates(listener: BlackboardUpdateListener) {
        this.blackboardUpdateListeners.add(listener);
        return () => {
            this.blackboardUpdateListeners.delete(listener);
        };
    }

    subscribeBlackboardLive(listener: BlackboardLiveListener) {
        this.blackboardLiveListeners.add(listener);
        return () => {
            this.blackboardLiveListeners.delete(listener);
        };
    }

    subscribeErrors(listener: ErrorListener) {
        this.errorListeners.add(listener);
        return () => {
            this.errorListeners.delete(listener);
        };
    }

    subscribeConnection(listener: (connected: boolean) => void) {
        this.connectionListeners.add(listener);
        listener(this.connected);
        return () => {
            this.connectionListeners.delete(listener);
        };
    }

    private notifyConnection() {
        this.connectionListeners.forEach((listener) => listener(this.connected));
    }
}

export default new StompService();
