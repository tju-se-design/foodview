import { request } from "@/request";

export type Trial = {
  trialId: number;
  stallDishId: number;
  description?: string;
  startAt: string;
  endAt: string;
  acceptingFeedback: boolean;
};

export function currentTrial(stallDishId: number) {
  return request<Trial | null>("/trials/current", { data: { stallDishId } });
}

export function createTrial(stallDishId: number, startAt: string, endAt: string, description: string) {
  return request<Trial>("/trials", { method: "POST", data: { stallDishId, startAt, endAt, description } });
}

export function endTrial(id: number) {
  return request<null>("/trials/" + id + "/end", { method: "POST" });
}

export function submitTrial(id: number, scores: number[], wantPromote: boolean, comment: string) {
  const [tasteScore, priceScore, portionScore, supplyScore, hygieneScore] = scores;
  return request<null>("/trials/" + id + "/feedbacks", {
    method: "POST", data: { tasteScore, priceScore, portionScore, supplyScore, hygieneScore, wantPromote, comment },
  });
}
