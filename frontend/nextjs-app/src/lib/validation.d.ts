import type { TicketStatus } from "./types";

export function validateEmail(email: unknown): boolean;
export function validateTicketInput(input: { title?: string; description?: string }): {
  valid: boolean;
  errors: Record<string, string>;
};
export function getAllowedNextStatuses(currentStatus: TicketStatus): TicketStatus[];
