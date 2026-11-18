export function payload(response) {
  return response?.data?.data ?? null
}

export function pageData(response) {
  return response?.data?.data ?? { items: [], total: 0, page: 1, pageSize: 10 }
}
