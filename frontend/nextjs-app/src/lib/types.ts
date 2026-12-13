export type Role = "EMPLOYEE" | "TECHNICIAN" | "ADMIN";
export type Priority = "LOW" | "MEDIUM" | "HIGH" | "CRITICAL";
export type TicketStatus =
  | "OPEN"
  | "AI_PENDING"
  | "TRIAGED"
  | "ASSIGNED"
  | "IN_PROGRESS"
  | "WAITING_FOR_USER"
  | "RESOLVED"
  | "CLOSED"
  | "AI_FAILED";

export interface UserSummary {
  id: string;
  email: string;
  fullName: string;
  role: Role;
  available: boolean;
  maxConcurrentTickets: number;
}

export interface AuthResponse {
  accessToken: string;
  refreshToken: string;
  tokenType: string;
  expiresInMs: number;
  user: UserSummary;
}

export interface Category {
  id: string;
  code: string;
  name: string;
  description: string | null;
  active: boolean;
}

export interface Ticket {
  id: string;
  reference: string;
  title: string;
  description: string;
  categoryCode: string | null;
  categoryName: string | null;
  priority: Priority;
  status: TicketStatus;
  creatorId: string;
  creatorName: string;
  technicianId: string | null;
  technicianName: string | null;
  resolutionReport: string | null;
  resolvedAt: string | null;
  closedAt: string | null;
  createdAt: string;
  updatedAt: string;
}

export interface PageMetadata {
  size: number;
  number: number;
  totalElements: number;
  totalPages: number;
}

export interface PagedResponse<T> {
  content: T[];
  page: PageMetadata;
}

export interface TicketComment {
  id: string;
  ticketId: string;
  authorId: string;
  authorName: string;
  authorRole: Role;
  content: string;
  resolutionReport: boolean;
  createdAt: string;
}

export interface TicketHistoryItem {
  id: string;
  ticketId: string;
  actorId: string | null;
  action: string;
  oldStatus: TicketStatus | null;
  newStatus: TicketStatus | null;
  details: string | null;
  createdAt: string;
}

export interface TechnicianSkill {
  id: string;
  categoryId: string;
  categoryCode: string;
  categoryName: string;
  proficiencyLevel: number;
}

export interface TechnicianWorkload {
  technicianId: string;
  email: string;
  fullName: string;
  available: boolean;
  activeTickets: number;
  maxConcurrentTickets: number;
  eligibleForAssignment: boolean;
  skills: TechnicianSkill[];
}

export interface DashboardStats {
  totalTickets: number;
  byStatus: Record<TicketStatus, number>;
  byPriority: Record<Priority, number>;
  availableTechnicians: number;
}
