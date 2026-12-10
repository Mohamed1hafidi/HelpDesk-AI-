/**
 * Client-side validation helpers aligned with helpdesk-core backend constraints
 * and testable directly via Node.js native test runner (Atelier 3).
 */

export function validateEmail(email) {
  if (typeof email !== "string") return false;
  const trimmed = email.trim();
  return /^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(trimmed);
}

export function validateTicketInput({ title, description }) {
  const errors = {};
  const cleanTitle = typeof title === "string" ? title.trim() : "";
  const cleanDescription = typeof description === "string" ? description.trim() : "";

  if (cleanTitle.length < 5 || cleanTitle.length > 200) {
    errors.title = "Le titre doit contenir entre 5 et 200 caractères.";
  }
  if (cleanDescription.length < 10 || cleanDescription.length > 5000) {
    errors.description = "La description doit contenir entre 10 et 5000 caractères.";
  }

  return {
    valid: Object.keys(errors).length === 0,
    errors,
  };
}

export function getAllowedNextStatuses(currentStatus) {
  const transitions = {
    OPEN: ["TRIAGED", "ASSIGNED", "IN_PROGRESS"],
    AI_PENDING: ["TRIAGED", "ASSIGNED", "AI_FAILED"],
    AI_FAILED: ["TRIAGED", "ASSIGNED"],
    TRIAGED: ["ASSIGNED", "IN_PROGRESS"],
    ASSIGNED: ["IN_PROGRESS", "WAITING_FOR_USER", "TRIAGED"],
    IN_PROGRESS: ["WAITING_FOR_USER", "RESOLVED", "ASSIGNED"],
    WAITING_FOR_USER: ["IN_PROGRESS", "RESOLVED"],
    RESOLVED: ["CLOSED", "IN_PROGRESS"],
    CLOSED: [],
  };
  return transitions[currentStatus] || [];
}
