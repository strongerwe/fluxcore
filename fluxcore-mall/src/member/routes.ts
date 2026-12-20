import { catalogEnabled } from "../catalog/routes";
export const addressesEnabled = import.meta.env.VITE_ADDRESS_LOCAL === "true";
export const cartEnabled =
  catalogEnabled && import.meta.env.VITE_CART_LOCAL === "true";
export function privateTarget(
  path: string,
  addresses = addressesEnabled,
  cart = cartEnabled,
) {
  return (
    (addresses && path === "/account/addresses") || (cart && path === "/cart")
  );
}
