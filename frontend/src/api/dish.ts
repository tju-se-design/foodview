import { request } from "@/request";

export type RegularSupply = "AVAILABLE" | "SOLD_OUT" | "REGULAR_LIMITED";
export type Listing = "LISTED" | "OFF_SHELF";

export interface Dish {
  stallDishId: number;
  dishArchiveId: number;
  canteenId: number;
  stallId: number;
  dishName: string;
  category: string;
  description: string | null;
  canteenName: string;
  stallName: string;
  floorLocation: string | null;
  priceCents: number;
  supplyStatus: RegularSupply | "TRIAL_LIMITED" | "OFF_SHELF";
  listingStatus: Listing;
  limitedStartAt: string | null;
  limitedEndAt: string | null;
  avgScores?: DishScores | null;
}

export interface DishScores {
  taste: number;
  price: number;
  portion: number;
  supply: number;
  hygiene: number;
}

export interface DishSearch {
  keyword: string;
  canteenId?: number;
  minPriceCents?: number;
  maxPriceCents?: number;
  sort?: "RELEVANCE" | "PRICE_ASC";
}

export interface DishArchive {
  id: number;
  dishName: string;
  category: string;
}

export interface PublicDishReview {
  authorNickname: string;
  tasteScore: number;
  priceScore: number;
  portionScore: number;
  supplyScore: number;
  hygieneScore: number;
  content: string | null;
  isEdited?: boolean;
}

interface PageResult<T> {
  records: T[];
  total: number;
  page: number;
  size: number;
}

export function searchDishes(filters: DishSearch, page: number) {
  return request<PageResult<Dish>>("/dishes/search", { data: { ...filters, page } });
}

export function getDish(id: number) {
  return request<Dish>(`/stall-dishes/${id}`);
}

export function listPublicDishReviews(stallDishId: number, page: number) {
  return request<PageResult<PublicDishReview>>(`/stall-dishes/${stallDishId}/reviews`, {
    data: { page, size: 10 },
  });
}

export function listManagedDishes(stallId: number) {
  return request<Dish[]>(`/staff/stalls/${stallId}/dishes`);
}

export function findArchives(keyword: string, page: number) {
  return request<PageResult<DishArchive>>("/admin/dish-archives", { data: { keyword, page } });
}

export function createDish(
  stallId: number,
  form: { dishArchiveId?: number; dishName?: string; category?: string; description?: string; priceCents: number },
) {
  return request<number>(`/admin/stalls/${stallId}/dishes`, { method: "POST", data: form });
}

export function updateListing(id: number, listingStatus: Listing) {
  return request<null>(`/admin/stall-dishes/${id}/listing`, { method: "POST", data: { listingStatus } });
}

export function updateSupply(id: number, supplyStatus: RegularSupply, limitedStartAt?: string, limitedEndAt?: string) {
  return request<null>(`/staff/stall-dishes/${id}/supply`, {
    method: "POST",
    data: { supplyStatus, limitedStartAt, limitedEndAt },
  });
}

export function updatePrice(id: number, newPriceCents: number) {
  return request<null>(`/staff/stall-dishes/${id}/price`, { method: "POST", data: { newPriceCents } });
}
