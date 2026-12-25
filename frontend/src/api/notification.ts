import { request } from "@/request";

export interface NotificationItem {
  id: number;
  ticketId: number | null;
  bizType: string;
  title: string;
  content: string;
  isRead: boolean;
  createdAt: string;
}

export interface NotificationPage {
  records: NotificationItem[];
  total: number;
  page: number;
  size: number;
  unreadCount: number;
}

export function getNotifications(params: { isRead?: boolean; page?: number; size?: number } = {}) {
  const query: string[] = [];
  if (params.isRead !== undefined) {
    query.push(`isRead=${params.isRead}`);
  }
  if (params.page !== undefined) {
    query.push(`page=${params.page}`);
  }
  if (params.size !== undefined) {
    query.push(`size=${params.size}`);
  }
  const suffix = query.length > 0 ? `?${query.join("&")}` : "";
  return request<NotificationPage>(`/notifications${suffix}`, {
    method: "GET",
  });
}

export function markNotificationRead(id: number) {
  return request<null>(`/notifications/${id}/read`, {
    method: "PATCH",
  });
}
