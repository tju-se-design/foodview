/**
 * 统一请求入口，页面和 api/ 只走这里，不直接调 uni.request。
 *
 * H5 走 Vite 代理（/api → localhost:8080）；小程序没有代理，必须给绝对地址，
 * 本地开发用 VITE_API_BASE=http://localhost:8080/api，真机要换成备案过的 HTTPS 域名。
 */

export const TOKEN_STORAGE_KEY = "foodview_access_token";

interface Envelope<T> {
  code: number;
  message: string;
  data: T;
}

export class ApiError extends Error {
  readonly code: number;
  readonly httpStatus?: number;

  constructor(code: number, message: string, httpStatus?: number) {
    super(message);
    this.code = code;
    this.httpStatus = httpStatus;
  }
}

type UnauthorizedHandler = () => void;

let unauthorizedHandler: UnauthorizedHandler | null = null;
let handlingUnauthorized = false;
let lastHandledToken = "";

export function registerUnauthorizedHandler(handler: UnauthorizedHandler): void {
  unauthorizedHandler = handler;
}

export function getStoredToken(): string {
  try {
    const value = uni.getStorageSync(TOKEN_STORAGE_KEY);
    return typeof value === "string" ? value : "";
  } catch {
    return "";
  }
}

export function setStoredToken(token: string): void {
  if (token !== lastHandledToken) {
    lastHandledToken = "";
    handlingUnauthorized = false;
  }
  uni.setStorageSync(TOKEN_STORAGE_KEY, token);
}

export function clearStoredToken(): void {
  try {
    uni.removeStorageSync(TOKEN_STORAGE_KEY);
  } catch {
    // ignore storage errors on logout/reset
  }
}

function handleUnauthorizedOnce(requestToken: string): void {
  const currentToken = getStoredToken();
  // 旧请求在切换账号/重新登录后才返回 401 时，严禁清空当前新会话
  if (requestToken !== currentToken) {
    return;
  }
  // 同一会话多个并发请求同时 401 时，仅清一次并合并提示
  if (handlingUnauthorized && requestToken === lastHandledToken) {
    return;
  }
  handlingUnauthorized = true;
  lastHandledToken = requestToken;
  clearStoredToken();
  try {
    unauthorizedHandler?.();
  } finally {
    setTimeout(() => {
      handlingUnauthorized = false;
    }, 300);
  }
}

// H5 走 Vite 代理，用相对路径即可；小程序没有代理，必须给绝对地址：
// 本地开发用 VITE_API_BASE=http://localhost:8080/api，真机换成备案过的 HTTPS 域名。
let baseUrl = "/api";
// #ifndef H5
baseUrl = import.meta.env.VITE_API_BASE ?? "http://localhost:8080/api";
// #endif

// 微信小程序 wx.request 不支持 HTTP PATCH；类型层仅允许 uni.request 原生支持的方法，
// 防止调用方误发 PATCH 导致小程序运行时失败。
export type HttpMethod = NonNullable<UniApp.RequestOptions["method"]>;

export type RequestOptions = Omit<
  UniApp.RequestOptions,
  "url" | "success" | "fail" | "method"
> & {
  method?: HttpMethod;
};

export function request<T>(
  path: string,
  options: RequestOptions = {},
): Promise<T> {
  const requestToken = getStoredToken();
  const headers: Record<string, string> = {
    ...(options.header as Record<string, string> | undefined),
  };
  if (requestToken && !headers.Authorization && !headers.authorization) {
    headers.Authorization = `Bearer ${requestToken}`;
  }

  return new Promise<T>((resolve, reject) => {
    uni.request({
      ...options,
      method: options.method,
      header: headers,
      url: `${baseUrl}${path}`,
      success: (response) => {
        const body = response.data as Envelope<T> | undefined;
        if (response.statusCode >= 200 && response.statusCode < 300 && body?.code === 0) {
          resolve(body.data);
          return;
        }
        // 严格区分 401（未认证/会话失效）与 403 / 1002（密码校验失败）：
        // 仅真正的未认证或会话失效且仍属当前会话时才清 token 回访客态
        const isSessionInvalid = (response.statusCode === 401 && body?.code !== 1002) || body?.code === 401;
        if (isSessionInvalid) {
          handleUnauthorizedOnce(requestToken);
        }
        reject(
          new ApiError(
            body?.code ?? response.statusCode,
            body?.message ?? `HTTP ${response.statusCode}`,
            response.statusCode,
          ),
        );
      },
      fail: (error) => reject(new ApiError(-1, error.errMsg)),
    });
  });
}
