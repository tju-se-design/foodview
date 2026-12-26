import { request } from "@/request";

export interface Canteen {
  id: number;
  name: string;
  location: string | null;
  openHours: string | null;
  description: string | null;
  minPriceCents: number | null;
  maxPriceCents: number | null;
  status: "OPEN" | "CLOSED";
  listedDishCount: number;
}

export interface StallForm {
  name: string;
  floorLocation: string;
  openHours: string;
}

export interface Stall {
  name: string;
  floorLocation: string | null;
  openHours: string | null;
  id: number;
  canteenId: number;
  status: "ACTIVE" | "INACTIVE";
}

export interface CanteenDetail {
  canteen: Canteen;
  stalls: Stall[];
  categories: { category: string; count: number }[];
  priceBands: { minPriceCents: number; maxPriceCents: number; count: number }[];
}

export function listCanteens() {
  return request<Canteen[]>("/canteens");
}

export function getCanteen(id: number) {
  return request<CanteenDetail>(`/canteens/${id}`);
}

export function listManagedStalls(canteenId: number) {
  return request<Stall[]>("/admin/stalls", { data: { canteenId } });
}

export function createStall(canteenId: number, form: StallForm) {
  return request<Stall>("/admin/stalls", { method: "POST", data: { ...form, canteenId } });
}

export function updateStall(id: number, form: StallForm & { status: Stall["status"] }) {
  return request<Stall>(`/admin/stalls/${id}`, { method: "PUT", data: form });
}
