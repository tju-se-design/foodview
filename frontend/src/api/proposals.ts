import type { DishArchive } from "@/api/dish";
import { request } from "@/request";

export interface Proposal {
  id: number;
  proposedName: string;
  description: string;
  expectedStallId: number | null;
  expectedCanteenName: string | null;
  expectedStallName: string | null;
  voteCount: number;
  voted: boolean;
}

export function listProposals(page: number, sort: "LATEST" | "VOTES") {
  return request<{ records: Proposal[]; total: number }>(
    `/proposals?page=${page}&size=10&sortBy=${sort}`,
  );
}

export function matchProposals(proposedName: string) {
  return request<DishArchive[]>("/proposals/matches", { data: { proposedName } });
}

export function submitProposal(proposedName: string, description: string, expectedStallId?: number) {
  return request<number>("/proposals", {
    method: "POST",
    data: { proposedName, description, expectedStallId },
  });
}

export function setProposalVote(id: number, voted: boolean) {
  return request<null>(`/proposals/${id}/vote`, { method: voted ? "PUT" : "DELETE" });
}
