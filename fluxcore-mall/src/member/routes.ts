import { privateOffer } from "../marketing/model";
import { catalogEnabled } from "../catalog/routes";
export const addressesEnabled = import.meta.env.VITE_ADDRESS_LOCAL === "true";
export const cartEnabled =
  catalogEnabled && import.meta.env.VITE_CART_LOCAL === "true";
export const ordersEnabled =
  addressesEnabled &&
  catalogEnabled &&
  import.meta.env.VITE_INVENTORY_LOCAL === "true" &&
  import.meta.env.VITE_ORDER_LOCAL === "true";
export function privateTarget(
  path: string,
  addresses = addressesEnabled,
  cart = cartEnabled,
  orders = ordersEnabled,
) {
  return (
    privateOffer(path) ||
    (orders && /^\/(checkout|orders(\/FC[A-F0-9]{32})?)$/.test(path)) ||
    (addresses && path === "/account/addresses") ||
    (cart && path === "/cart")
  );
}
