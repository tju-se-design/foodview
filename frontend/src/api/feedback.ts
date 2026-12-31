import { request } from "@/request";

export const problemOptions = [
  { value: "FOREIGN_OBJECT", label: "异物" },
  { value: "PORTION_LESS", label: "分量不足" },
  { value: "PRICE_ABNORMAL", label: "价格异常" },
  { value: "LONG_QUEUE", label: "排队过长" },
  { value: "HYGIENE", label: "卫生" },
  { value: "OTHER", label: "其他（请填写说明）" },
] as const;

export type ProblemType = typeof problemOptions[number]["value"];

export const ticketStatusLabels = {
  PENDING: "待受理",
  ACCEPTED: "已受理",
  PROCESSING: "处理中",
  REPLIED: "已回复",
  CLOSED: "已关闭",
  REJECTED: "已拒绝",
} as const;
export type TicketStatus = keyof typeof ticketStatusLabels;

export interface ReviewInput {
  stallDishId: number;
  tasteScore: number;
  priceScore: number;
  portionScore: number;
  supplyScore: number;
  hygieneScore: number;
  content: string;
  problemTypes: ProblemType[];
}

export interface CreatedReview {
  reviewId: number;
  ticketId: number | null;
  ticketStatus: TicketStatus | null;
  submittedAt: string;
}

export interface FeedbackTicket {
  ticketId: number;
  reviewId: number | null;
  stallDishId: number;
  stallId: number;
  canteenId: number;
  dishName: string | null;
  stallName: string | null;
  canteenName: string | null;
  problemTypes: ProblemType[];
  status: TicketStatus;
  submittedAt: string;
}

export function submitReview(input: ReviewInput) {
  return request<CreatedReview>("/reviews", { method: "POST", data: input });
}

export function listMyFeedback(page: number, status?: TicketStatus) {
  return request<{ records: FeedbackTicket[]; total: number; page: number; size: number }>("/my/feedback-tickets", {
    data: { page, size: 20, ...(status ? { status } : {}) },
  });
}
