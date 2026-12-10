"use client";

import { useCallback, useEffect, useState } from "react";
import { useParams, useRouter } from "next/navigation";
import { useAuth } from "@/context/AuthContext";
import { api, ApiError } from "@/lib/api";
import type {
  TechnicianWorkload,
  Ticket,
  TicketComment,
  TicketHistoryItem,
  TicketStatus,
} from "@/lib/types";
import { getAllowedNextStatuses } from "@/lib/validation.mjs";
import { PriorityBadge, StatusBadge } from "@/components/StatusBadge";

export default function TicketDetailPage() {
  const params = useParams<{ id: string }>();
  const ticketId = params.id;
  const { user, accessToken, loading } = useAuth();
  const router = useRouter();

  const [ticket, setTicket] = useState<Ticket | null>(null);
  const [comments, setComments] = useState<TicketComment[]>([]);
  const [history, setHistory] = useState<TicketHistoryItem[]>([]);
  const [workloads, setWorkloads] = useState<TechnicianWorkload[]>([]);

  const [selectedTechId, setSelectedTechId] = useState("");
  const [targetStatus, setTargetStatus] = useState<TicketStatus | "">("");
  const [resolutionReport, setResolutionReport] = useState("");
  const [reopenReason, setReopenReason] = useState("");
  const [commentText, setCommentText] = useState("");
  const [error, setError] = useState("");
  const [actionBusy, setActionBusy] = useState(false);

  useEffect(() => {
    if (!loading && !user) {
      router.replace("/");
    }
  }, [loading, user, router]);

  const loadAll = useCallback(async () => {
    if (!accessToken || !user || !ticketId) return;
    setError("");
    try {
      const [t, c, h] = await Promise.all([
        api.getTicket(accessToken, ticketId),
        api.listComments(accessToken, ticketId),
        api.getHistory(accessToken, ticketId),
      ]);
      setTicket(t);
      setComments(c);
      setHistory(h);

      const allowed = getAllowedNextStatuses(t.status);
      setTargetStatus(allowed[0] || "");

      if (user.role === "ADMIN") {
        const w = await api.getWorkloads(accessToken);
        setWorkloads(w);
        const eligible = w.find((item) => item.eligibleForAssignment);
        if (eligible) setSelectedTechId(eligible.technicianId);
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Erreur de chargement du ticket.");
    }
  }, [accessToken, user, ticketId]);

  useEffect(() => {
    loadAll();
  }, [loadAll]);

  const handleAssign = async () => {
    if (!accessToken || !ticket || !selectedTechId) return;
    setActionBusy(true);
    setError("");
    try {
      await api.assignTicket(accessToken, ticket.id, selectedTechId);
      await loadAll();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Échec de l'assignation.");
    } finally {
      setActionBusy(false);
    }
  };

  const handleStatusUpdate = async () => {
    if (!accessToken || !ticket || !targetStatus) return;
    setActionBusy(true);
    setError("");
    try {
      await api.updateTicketStatus(accessToken, ticket.id, {
        status: targetStatus,
        resolutionReport: targetStatus === "RESOLVED" ? resolutionReport : undefined,
      });
      setResolutionReport("");
      await loadAll();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Transition invalide.");
    } finally {
      setActionBusy(false);
    }
  };

  const handleReopen = async () => {
    if (!accessToken || !ticket || reopenReason.trim().length < 5) {
      setError("Veuillez fournir un motif d'au moins 5 caractères pour réouvrir.");
      return;
    }
    setActionBusy(true);
    setError("");
    try {
      await api.reopenTicket(accessToken, ticket.id, reopenReason);
      setReopenReason("");
      await loadAll();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Réouverture refusée.");
    } finally {
      setActionBusy(false);
    }
  };

  const handleAddComment = async (e: React.FormEvent) => {
    e.preventDefault();
    if (!accessToken || !ticket || commentText.trim().length < 2) return;
    setActionBusy(true);
    setError("");
    try {
      await api.addComment(accessToken, ticket.id, {
        content: commentText,
        resolutionReport: false,
      });
      setCommentText("");
      await loadAll();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Impossible d'ajouter le commentaire.");
    } finally {
      setActionBusy(false);
    }
  };

  if (loading || !user) {
    return <p className="py-12 text-center text-slate-500">Chargement...</p>;
  }

  if (!ticket) {
    return (
      <div className="rounded-lg border border-slate-200 bg-white p-6">
        {error ? <p className="text-rose-700">{error}</p> : <p>Chargement du ticket...</p>}
      </div>
    );
  }

  const nextStatuses: TicketStatus[] = getAllowedNextStatuses(ticket.status);

  return (
    <div className="space-y-6">
      {error && (
        <p className="rounded-md bg-rose-50 px-4 py-3 text-sm text-rose-700">{error}</p>
      )}

      <div className="rounded-xl border border-slate-200 bg-white p-6 shadow-sm">
        <div className="flex flex-wrap items-start justify-between gap-4">
          <div>
            <span className="font-mono text-xs text-slate-500">{ticket.reference}</span>
            <h1 className="mt-1 text-2xl font-bold text-slate-900">{ticket.title}</h1>
            <p className="mt-1 text-sm text-slate-500">
              Créé par {ticket.creatorName} · Catégorie {ticket.categoryCode || "OTHER"} · Technicien :{" "}
              {ticket.technicianName || "Non assigné"}
            </p>
          </div>
          <div className="flex items-center gap-2">
            <PriorityBadge priority={ticket.priority} />
            <StatusBadge status={ticket.status} />
          </div>
        </div>

        <p className="mt-4 whitespace-pre-wrap rounded-md bg-slate-50 p-4 text-sm text-slate-800">
          {ticket.description}
        </p>

        {ticket.resolutionReport && (
          <div className="mt-4 rounded-md border border-emerald-200 bg-emerald-50 p-4 text-sm">
            <p className="font-semibold text-emerald-900">Rapport de résolution</p>
            <p className="mt-1 text-emerald-800">{ticket.resolutionReport}</p>
          </div>
        )}
      </div>

      {user.role === "ADMIN" && ticket.status !== "CLOSED" && ticket.status !== "RESOLVED" && (
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <h2 className="text-base font-semibold text-slate-900">Assigner un technicien</h2>
          <div className="mt-3 flex flex-wrap gap-3">
            <select
              value={selectedTechId}
              onChange={(e) => setSelectedTechId(e.target.value)}
              className="min-w-[260px] rounded-md border border-slate-300 px-3 py-2 text-sm"
            >
              {workloads.map((w) => (
                <option key={w.technicianId} value={w.technicianId} disabled={!w.eligibleForAssignment}>
                  {w.fullName} ({w.activeTickets}/{w.maxConcurrentTickets})
                  {w.eligibleForAssignment ? "" : " - Indisponible/Plein"}
                </option>
              ))}
            </select>
            <button
              onClick={handleAssign}
              disabled={actionBusy || !selectedTechId}
              className="rounded-md bg-amber-600 px-4 py-2 text-sm font-semibold text-white hover:bg-amber-700 disabled:opacity-50"
            >
              Assigner
            </button>
          </div>
        </div>
      )}

      {(user.role === "ADMIN" || user.role === "TECHNICIAN") && nextStatuses.length > 0 && (
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <h2 className="text-base font-semibold text-slate-900">Mettre à jour le statut</h2>
          <div className="mt-3 space-y-3">
            <div className="flex flex-wrap gap-3">
              <select
                value={targetStatus}
                onChange={(e) => setTargetStatus(e.target.value as TicketStatus)}
                className="rounded-md border border-slate-300 px-3 py-2 text-sm"
              >
                {nextStatuses.map((s) => (
                  <option key={s} value={s}>
                    {s}
                  </option>
                ))}
              </select>
              <button
                onClick={handleStatusUpdate}
                disabled={actionBusy || !targetStatus}
                className="rounded-md bg-blue-600 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-700 disabled:opacity-50"
              >
                Appliquer la transition
              </button>
            </div>
            {targetStatus === "RESOLVED" && (
              <textarea
                rows={3}
                value={resolutionReport}
                onChange={(e) => setResolutionReport(e.target.value)}
                placeholder="Rapport de résolution obligatoire..."
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
            )}
          </div>
        </div>
      )}

      {ticket.status === "CLOSED" && (user.role === "ADMIN" || user.id === ticket.creatorId) && (
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <h2 className="text-base font-semibold text-slate-900">Réouverture autorisée</h2>
          <div className="mt-3 flex flex-wrap gap-3">
            <input
              type="text"
              value={reopenReason}
              onChange={(e) => setReopenReason(e.target.value)}
              placeholder="Motif de réouverture..."
              className="min-w-[260px] flex-1 rounded-md border border-slate-300 px-3 py-2 text-sm"
            />
            <button
              onClick={handleReopen}
              disabled={actionBusy}
              className="rounded-md bg-slate-800 px-4 py-2 text-sm font-semibold text-white hover:bg-slate-900"
            >
              Réouvrir le ticket
            </button>
          </div>
        </div>
      )}

      <div className="grid grid-cols-1 gap-6 lg:grid-cols-2">
        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <h2 className="text-base font-semibold text-slate-900">Commentaires ({comments.length})</h2>
          <div className="mt-3 space-y-3">
            {comments.map((c) => (
              <div key={c.id} className="rounded-md border border-slate-100 bg-slate-50 p-3 text-sm">
                <div className="flex justify-between text-xs text-slate-500">
                  <span className="font-semibold text-slate-700">
                    {c.authorName} ({c.authorRole})
                  </span>
                  <span>{new Date(c.createdAt).toLocaleString("fr-FR")}</span>
                </div>
                <p className="mt-1 text-slate-800">{c.content}</p>
              </div>
            ))}
          </div>

          {ticket.status !== "CLOSED" && (
            <form onSubmit={handleAddComment} className="mt-4 space-y-2">
              <textarea
                rows={2}
                value={commentText}
                onChange={(e) => setCommentText(e.target.value)}
                placeholder="Ajouter un commentaire..."
                className="w-full rounded-md border border-slate-300 px-3 py-2 text-sm"
              />
              <button
                type="submit"
                disabled={actionBusy}
                className="rounded-md bg-slate-800 px-3 py-1.5 text-sm font-medium text-white hover:bg-slate-900"
              >
                Publier
              </button>
            </form>
          )}
        </div>

        <div className="rounded-xl border border-slate-200 bg-white p-5">
          <h2 className="text-base font-semibold text-slate-900">Historique d&apos;audit</h2>
          <ul className="mt-3 space-y-2 text-sm">
            {history.map((item) => (
              <li key={item.id} className="border-l-2 border-blue-500 pl-3">
                <p className="font-medium text-slate-800">
                  {item.action} {item.oldStatus && item.newStatus ? `(${item.oldStatus} → ${item.newStatus})` : ""}
                </p>
                {item.details && <p className="text-xs text-slate-600">{item.details}</p>}
                <p className="text-xs text-slate-400">
                  {new Date(item.createdAt).toLocaleString("fr-FR")}
                </p>
              </li>
            ))}
          </ul>
        </div>
      </div>
    </div>
  );
}
