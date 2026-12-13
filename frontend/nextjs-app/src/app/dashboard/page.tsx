"use client";

import { useCallback, useEffect, useState } from "react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useAuth } from "@/context/AuthContext";
import { api, ApiError } from "@/lib/api";
import type { DashboardStats, Priority, Ticket, TicketStatus } from "@/lib/types";
import { PriorityBadge, StatusBadge } from "@/components/StatusBadge";

const STATUSES: TicketStatus[] = [
  "OPEN",
  "AI_PENDING",
  "TRIAGED",
  "ASSIGNED",
  "IN_PROGRESS",
  "WAITING_FOR_USER",
  "RESOLVED",
  "CLOSED",
  "AI_FAILED",
];

const PRIORITIES: Priority[] = ["LOW", "MEDIUM", "HIGH", "CRITICAL"];

export default function DashboardPage() {
  const { user, accessToken, loading, refreshUser } = useAuth();
  const router = useRouter();

  const [tickets, setTickets] = useState<Ticket[]>([]);
  const [totalPages, setTotalPages] = useState(0);
  const [totalElements, setTotalElements] = useState(0);
  const [page, setPage] = useState(0);

  const [statusFilter, setStatusFilter] = useState<TicketStatus | "">("");
  const [priorityFilter, setPriorityFilter] = useState<Priority | "">("");
  const [keyword, setKeyword] = useState("");
  const [stats, setStats] = useState<DashboardStats | null>(null);
  const [fetching, setFetching] = useState(false);
  const [error, setError] = useState("");

  useEffect(() => {
    if (!loading && !user) {
      router.replace("/");
    }
  }, [loading, user, router]);

  const loadData = useCallback(async () => {
    if (!accessToken || !user) return;
    setFetching(true);
    setError("");
    try {
      const paged = await api.searchTickets(accessToken, {
        status: statusFilter,
        priority: priorityFilter,
        keyword,
        page,
        size: 10,
      });
      setTickets(paged.content);
      setTotalPages(paged.page.totalPages);
      setTotalElements(paged.page.totalElements);

      if (user.role === "ADMIN") {
        const dashStats = await api.getDashboardStats(accessToken);
        setStats(dashStats);
      }
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Impossible de charger les tickets.");
    } finally {
      setFetching(false);
    }
  }, [accessToken, user, statusFilter, priorityFilter, keyword, page]);

  useEffect(() => {
    loadData();
  }, [loadData]);

  const toggleAvailability = async () => {
    if (!accessToken || !user) return;
    try {
      await api.updateAvailability(accessToken, user.id, !user.available);
      await refreshUser();
    } catch (err) {
      setError(err instanceof ApiError ? err.message : "Erreur de mise à jour.");
    }
  };

  if (loading || !user) {
    return <p className="py-12 text-center text-slate-500">Chargement...</p>;
  }

  return (
    <div className="space-y-6">
      <div className="flex flex-wrap items-center justify-between gap-4">
        <div>
          <h1 className="text-2xl font-bold text-slate-900">
            {user.role === "EMPLOYEE" && "Mes Tickets"}
            {user.role === "TECHNICIAN" && "Incidents Assignés"}
            {user.role === "ADMIN" && "Supervision HelpDesk"}
          </h1>
          <p className="text-sm text-slate-500">
            {totalElements} ticket(s) correspondant aux filtres actuels
          </p>
        </div>

        <div className="flex items-center gap-3">
          {user.role === "TECHNICIAN" && (
            <button
              onClick={toggleAvailability}
              className={`rounded-md px-3 py-2 text-sm font-medium ${
                user.available
                  ? "bg-emerald-100 text-emerald-800 hover:bg-emerald-200"
                  : "bg-slate-200 text-slate-700 hover:bg-slate-300"
              }`}
            >
              Statut : {user.available ? "Disponible" : "Indisponible"}
            </button>
          )}
          {user.role !== "TECHNICIAN" && (
            <Link
              href="/tickets/new"
              id="new-ticket-link"
              className="rounded-md bg-blue-600 px-4 py-2 text-sm font-semibold text-white hover:bg-blue-700"
            >
              + Nouveau Ticket
            </Link>
          )}
        </div>
      </div>

      {stats && (
        <div className="grid grid-cols-2 gap-4 md:grid-cols-4">
          <div className="rounded-lg border border-slate-200 bg-white p-4">
            <p className="text-xs font-medium uppercase text-slate-500">Total Tickets</p>
            <p className="mt-1 text-2xl font-bold">{stats.totalTickets}</p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-white p-4">
            <p className="text-xs font-medium uppercase text-slate-500">Ouverts / En cours</p>
            <p className="mt-1 text-2xl font-bold">
              {(stats.byStatus.OPEN || 0) + (stats.byStatus.IN_PROGRESS || 0)}
            </p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-white p-4">
            <p className="text-xs font-medium uppercase text-slate-500">Critiques</p>
            <p className="mt-1 text-2xl font-bold text-rose-600">{stats.byPriority.CRITICAL || 0}</p>
          </div>
          <div className="rounded-lg border border-slate-200 bg-white p-4">
            <p className="text-xs font-medium uppercase text-slate-500">Techniciens Dispo</p>
            <p className="mt-1 text-2xl font-bold text-emerald-600">{stats.availableTechnicians}</p>
          </div>
        </div>
      )}

      <div className="flex flex-wrap gap-3 rounded-lg border border-slate-200 bg-white p-4">
        <input
          id="filter-keyword"
          type="text"
          value={keyword}
          onChange={(e) => {
            setKeyword(e.target.value);
            setPage(0);
          }}
          placeholder="Rechercher par titre, référence..."
          className="min-w-[220px] flex-1 rounded-md border border-slate-300 px-3 py-1.5 text-sm"
        />
        <select
          id="filter-status"
          value={statusFilter}
          onChange={(e) => {
            setStatusFilter(e.target.value as TicketStatus | "");
            setPage(0);
          }}
          className="rounded-md border border-slate-300 px-3 py-1.5 text-sm"
        >
          <option value="">Tous les statuts</option>
          {STATUSES.map((s) => (
            <option key={s} value={s}>
              {s}
            </option>
          ))}
        </select>
        <select
          id="filter-priority"
          value={priorityFilter}
          onChange={(e) => {
            setPriorityFilter(e.target.value as Priority | "");
            setPage(0);
          }}
          className="rounded-md border border-slate-300 px-3 py-1.5 text-sm"
        >
          <option value="">Toutes priorités</option>
          {PRIORITIES.map((p) => (
            <option key={p} value={p}>
              {p}
            </option>
          ))}
        </select>
      </div>

      {error && (
        <p className="rounded-md bg-rose-50 px-4 py-3 text-sm text-rose-700">{error}</p>
      )}

      <div className="overflow-hidden rounded-lg border border-slate-200 bg-white">
        {fetching ? (
          <p className="p-6 text-center text-sm text-slate-500">Chargement des tickets...</p>
        ) : tickets.length === 0 ? (
          <p className="p-6 text-center text-sm text-slate-500">Aucun ticket trouvé.</p>
        ) : (
          <table id="ticket-list" className="w-full text-left text-sm">
            <thead className="border-b border-slate-200 bg-slate-50 text-xs uppercase text-slate-500">
              <tr>
                <th className="px-4 py-3">Référence</th>
                <th className="px-4 py-3">Titre</th>
                <th className="px-4 py-3">Catégorie</th>
                <th className="px-4 py-3">Priorité</th>
                <th className="px-4 py-3">Statut</th>
                <th className="px-4 py-3">Technicien</th>
              </tr>
            </thead>
            <tbody className="divide-y divide-slate-100">
              {tickets.map((t) => (
                <tr key={t.id} className="ticket-row hover:bg-slate-50">
                  <td className="px-4 py-3 font-mono text-xs text-slate-600">{t.reference}</td>
                  <td className="px-4 py-3 font-medium">
                    <Link href={`/tickets/${t.id}`} className="text-blue-600 hover:underline">
                      {t.title}
                    </Link>
                  </td>
                  <td className="px-4 py-3 text-slate-600">{t.categoryCode || "OTHER"}</td>
                  <td className="px-4 py-3">
                    <PriorityBadge priority={t.priority} />
                  </td>
                  <td className="px-4 py-3">
                    <StatusBadge status={t.status} />
                  </td>
                  <td className="px-4 py-3 text-slate-600">
                    {t.technicianName || <span className="italic text-slate-400">Non assigné</span>}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        )}
      </div>

      {totalPages > 1 && (
        <div className="flex items-center justify-end gap-2 text-sm">
          <button
            disabled={page === 0}
            onClick={() => setPage((p) => p - 1)}
            className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40"
          >
            Précédent
          </button>
          <span>
            Page {page + 1} / {totalPages}
          </span>
          <button
            disabled={page + 1 >= totalPages}
            onClick={() => setPage((p) => p + 1)}
            className="rounded border border-slate-300 px-3 py-1 disabled:opacity-40"
          >
            Suivant
          </button>
        </div>
      )}
    </div>
  );
}
