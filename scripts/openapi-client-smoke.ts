import type { components, operations, paths } from "../build/contracts/openapi.js";

type Equal<Left, Right> =
  (<Value>() => Value extends Left ? 1 : 2) extends
  (<Value>() => Value extends Right ? 1 : 2)
    ? true
    : false;
type Assert<Condition extends true> = Condition;

export type RegisterPathUsesOperation = Assert<
  Equal<paths["/auth/register"]["post"], operations["register"]>
>;

export type RegisterRequest =
  operations["register"]["requestBody"]["content"]["application/json"];
export type RegisterResponse =
  operations["register"]["responses"][201]["content"]["application/json"];
export type DirectConversationRequest =
  operations["createDirectConversation"]["requestBody"]["content"]["application/json"];
export type SendMessageRequest =
  operations["sendMessage"]["requestBody"]["content"]["application/json"];
export type RealtimeTicketResponse =
  operations["createRealtimeTicket"]["responses"][200]["content"]["application/json"];
export type UnauthorizedResponse =
  operations["createRealtimeTicket"]["responses"][401]["content"]["application/json"];

export const registerRequest: RegisterRequest = {
  displayName: "Contract Consumer",
  email: "contract@example.test",
  password: "Bincang-contract-2026!",
  platform: "WEB",
};

export const directConversationRequest: DirectConversationRequest = {
  userId: "11111111-1111-1111-1111-111111111111",
};

export const sendMessageRequest: SendMessageRequest = {
  clientMessageId: "contract-message-1",
  body: "Generated client contract",
};

export function readAuthenticatedUser(response: RegisterResponse): components["schemas"]["UserResponse"] {
  return response.user;
}

export function readTicket(response: RealtimeTicketResponse): string {
  return response.ticket;
}

export function readUnauthorizedCode(response: UnauthorizedResponse): string {
  return response.error.code;
}
