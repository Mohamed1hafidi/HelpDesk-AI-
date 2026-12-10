import type {
  AuthResponse,
  Category,
  DashboardStats,
  PagedResponse,
  Priority,
  Role,
  TechnicianWorkload,
  Ticket,
  TicketComment,
  TicketHistoryItem,
  TicketStatus,
  UserSummary,
} from "./types";

const API_BASE = process.env.NEXT_PUBLIC_API_URL || "http://localhost:8082";

export class ApiError extends Error {
  status: number;
  fieldErrors?: Record<string, string>;

  constructor(message: string, status: number, fieldErrors?: Record<string, string>) {
    super(message);
    this.status = status;
    this.fieldErrors = fieldErrors;
  }
}

async function request<T>(
  path: string,
  options: RequestInit = {},
  token?: string | null
): Promise<T> {
  const headers = new Headers(options.headers || {});
  if (!headers.has("Content-Type") && options.body) {
    headers.set("Content-Type", "application/json");
  }
  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }

  const response = await fetch(`${API_BASE}${path}`, {
    ...options,
    headers,
  });

  if (response.status === 204) {
    return undefined as T;
  }

  const text = await response.text();
  const data = text ? JSON.parse(text) : null;

  if (!response.ok) {
    throw new ApiError(
      data?.message || `Erreur HTTP ${response.status}`,
      response.status,
      data?.fieldErrors
    );
  }

  return data as T;
}

export const api = {
  login: (email: string, password: string) =>
    request<AuthResponse>("/api/auth/login", {
      method: "POST",
      body: JSON.stringify({ email, password }),
    }),

  register: (email: string, password: string, fullName: string) =>
    request<AuthResponse>("/api/auth/register", {
      method: "POST",
      body: JSON.stringify({ email, password, fullName }),
    }),

  refresh: (refreshToken: string) =>
    request<AuthResponse>("/api/auth/refresh", {
      method: "POST",
      body: JSON.stringify({ refreshToken }),
    }),

  logout: (refreshToken: string) =>
    request<void>("/api/auth/logout", {
      method: "POST",
      body: JSON.stringify({ refreshToken }),
    }),

  me: (token: string) => request<UserSummary>("/api/auth/me", {}, token),

  listCategories: (token: string, activeOnly = true) =>
    request<Category[]>(`/api/categories?activeOnly=${activeOnly}`, {}, token),

  createCategory: (
    token: string,
    payload: { code: string; name: string; description?: string; active?: boolean }
  ) =>
    request<Category>(
      "/api/categories",
      { method: "POST", body: JSON.stringify(payload) },
      token
    ),

  searchTickets: (
    token: string,
    params: {
      status?: TicketStatus | "";
      priority?: Priority | "";
      categoryCode?: string;
      keyword?: string;
      page?: number;
      size?: number;
    } = {}
  ) => {
    const query = new URLSearchParams();
    if (params.status) query.set("status", params.status);
    if (params.priority) query.set("priority", params.priority);
    if (params.categoryCode) query.set("categoryCode", params.categoryCode);
    if (params.keyword) query.set("keyword", params.keyword);
    query.set("page", String(params.page ?? 0));
    query.set("size", String(params.size ?? 10));
    return request<PagedResponse<Ticket>>(`/api/tickets?${query.toString()}`, {}, token);
  },

  getTicket: (token: string, id: string) =>
    request<Ticket>(`/api/tickets/${id}`, {}, token),

  createTicket: (
    token: string,
    payload: { title: string; description: string; categoryCode?: string; priority?: Priority }
  ) =>
    request<Ticket>(
      "/api/tickets",
      { method: "POST", body: JSON.stringify(payload) },
      token
    ),

  assignTicket: (token: string, ticketId: string, technicianId: string) =>
    request<Ticket>(
      `/api/tickets/${ticketId}/assign`,
      { method: "POST", body: JSON.stringify({ technicianId }) },
      token
    ),

  updateTicketStatus: (
    token: string,
    ticketId: string,
    payload: { status: TicketStatus; resolutionReport?: string; reason?: string }
  ) =>
    request<Ticket>(
      `/api/tickets/${ticketId}/status`,
      { method: "PATCH", body: JSON.stringify(payload) },
      token
    ),

  reopenTicket: (token: string, ticketId: string, reason: string) =>
    request<Ticket>(
      `/api/tickets/${ticketId}/reopen`,
      { method: "POST", body: JSON.stringify({ reason }) },
      token
    ),

  listComments: (token: string, ticketId: string) =>
    request<TicketComment[]>(`/api/tickets/${ticketId}/comments`, {}, token),

  addComment: (
    token: string,
    ticketId: string,
    payload: { content: string; resolutionReport: boolean }
  ) =>
    request<TicketComment>(
      `/api/tickets/${ticketId}/comments`,
      { method: "POST", body: JSON.stringify(payload) },
      token
    ),

  getHistory: (token: string, ticketId: string) =>
    request<TicketHistoryItem[]>(`/api/tickets/${ticketId}/history`, {}, token),

  getWorkloads: (token: string) =>
    request<TechnicianWorkload[]>("/api/technicians/workloads", {}, token),

  updateAvailability: (
    token: string,
    technicianId: string,
    available: boolean,
    maxConcurrentTickets?: number
  ) =>
    request<UserSummary>(
      `/api/technicians/${technicianId}/availability`,
      { method: "PATCH", body: JSON.stringify({ available, maxConcurrentTickets }) },
      token
    ),

  listUsers: (token: string) => request<UserSummary[]>("/api/admin/users", {}, token),

  createUser: (
    token: string,
    payload: { email: string; password: string; fullName: string; role: Role }
  ) =>
    request<UserSummary>(
      "/api/admin/users",
      { method: "POST", body: JSON.stringify(payload) },
      token
    ),

  getDashboardStats: (token: string) =>
    request<DashboardStats>("/api/admin/dashboard/stats", {}, token),
};
