export function formatPrice(paise) {
  if (!paise) return '—';
  return `₹${(paise / 100).toFixed(2)}`;
}
