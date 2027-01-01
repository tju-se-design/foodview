import { request } from "@/request";

export interface WantVote {
  wantVoteCount: number;
  voted: boolean;
}

export function wantVote(archiveId: number, method: "GET" | "PUT" | "DELETE" = "GET") {
  return request<WantVote>(`/dishes/${archiveId}/want-vote`, { method });
}
