export interface SpringPageMetadata {
  size: number;
  number: number;
  totalElements: number;
  totalPages: number;
}

export interface SpringPageResponse<T> {
  content: T[];
  page?: SpringPageMetadata;
  number?: number;
  size?: number;
  totalElements?: number;
  totalPages?: number;
  last?: boolean;
  hasNext?: boolean;
}

export interface NormalizedPage<T> {
  items: T[];
  pageNumber: number;
  pageSize: number;
  totalElements: number;
  totalPages: number;
  hasMore: boolean;
}

export function normalizeSpringPage<T>(
  response: SpringPageResponse<T> | T[] | null | undefined,
  requestedPage = 0,
  requestedSize = 20
): NormalizedPage<T> {
  if (!response) {
    return {
      items: [],
      pageNumber: requestedPage,
      pageSize: requestedSize,
      totalElements: 0,
      totalPages: 0,
      hasMore: false
    };
  }

  if (Array.isArray(response)) {
    return {
      items: response,
      pageNumber: requestedPage,
      pageSize: requestedSize,
      totalElements: response.length,
      totalPages: response.length > 0 ? 1 : 0,
      hasMore: false
    };
  }

  const items = Array.isArray(response.content) ? response.content : [];
  const meta = response.page;
  const pageNumber = meta?.number ?? response.number ?? requestedPage;
  const pageSize = meta?.size ?? response.size ?? requestedSize;
  const totalElements = meta?.totalElements ?? response.totalElements ?? items.length;
  const computedTotalPages = pageSize > 0 ? Math.ceil(totalElements / pageSize) : (items.length > 0 ? 1 : 0);
  const totalPages = meta?.totalPages ?? response.totalPages ?? computedTotalPages;

  let hasMore: boolean;
  if (typeof response.hasNext === 'boolean') {
    hasMore = response.hasNext;
  } else if (typeof response.last === 'boolean') {
    hasMore = !response.last;
  } else {
    hasMore = pageNumber + 1 < totalPages;
  }

  return {
    items,
    pageNumber,
    pageSize,
    totalElements,
    totalPages,
    hasMore
  };
}

export function appendUniqueByKey<T>(
  existing: T[],
  incoming: T[],
  keySelector: (item: T) => string
): T[] {
  if (!incoming || incoming.length === 0) {
    return existing;
  }
  const seen = new Set(existing.map(keySelector));
  const merged = [...existing];
  for (const item of incoming) {
    const key = keySelector(item);
    if (!seen.has(key)) {
      seen.add(key);
      merged.push(item);
    }
  }
  return merged;
}
