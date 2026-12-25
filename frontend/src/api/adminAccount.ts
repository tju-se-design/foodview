import { request } from "@/request";
import type { AccountInfo, AccountRole } from "@/api/auth";

export interface CreateInternalAccountPayload {
  username: string;
  initPassword: string;
  role: Exclude<AccountRole, "STUDENT">;
  nickname: string;
  boundCanteenId?: number | null;
  boundStallId?: number | null;
}

export function createInternalAccount(payload: CreateInternalAccountPayload) {
  return request<AccountInfo>("/admin/accounts", {
    method: "POST",
    data: payload,
  });
}

export function updateAccountStatus(id: number, status: "ACTIVE" | "DISABLED") {
  return request<AccountInfo>(`/admin/accounts/${id}/status`, {
    method: "PATCH",
    data: { status },
  });
}
