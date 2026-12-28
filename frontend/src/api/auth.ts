import { request } from "@/request";

export type AccountRole =
  | "STUDENT"
  | "STALL_STAFF"
  | "CANTEEN_ADMIN"
  | "SCHOOL_ADMIN"
  | "OPERATOR";

export interface AccountInfo {
  id: number;
  accountType: "STUDENT" | "INTERNAL";
  role: AccountRole;
  username: string | null;
  nickname: string;
  mustChangePassword: boolean;
  boundCanteenId: number | null;
  boundStallId: number | null;
  status: "ACTIVE" | "DISABLED";
}

export interface LoginResult {
  token: string;
  expiresAt: string;
  account: AccountInfo;
}

export function wechatLogin(code: string, nickname?: string) {
  return request<LoginResult>("/auth/wechat-login", {
    method: "POST",
    data: { code, nickname },
  });
}

export function internalLogin(username: string, password: string) {
  let clientType = "H5";
  // #ifdef MP-WEIXIN
  clientType = "MP_WEIXIN";
  // #endif
  return request<LoginResult>("/auth/internal-login", {
    method: "POST",
    data: { username, password, clientType },
  });
}

export function devLogin(mockAccountKey: string) {
  return request<LoginResult>("/auth/dev-login", {
    method: "POST",
    data: { mockAccountKey },
  });
}

export function getMe() {
  return request<AccountInfo>("/auth/me", {
    method: "GET",
  });
}

export function changePassword(oldPassword: string, newPassword: string) {
  return request<null>("/auth/change-password", {
    method: "POST",
    data: { oldPassword, newPassword },
  });
}
