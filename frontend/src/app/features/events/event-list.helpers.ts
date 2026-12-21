import { Event, EventAccessStatus, PagedResponse } from '../../core/api/models/api.models';

export interface NormalizedEventPage {
  events: Event[];
  totalElements: number;
  hasMore: boolean;
}

/**
 * Normalizes a single event payload from either array or Spring Page responses.
 */
export function normalizeEventItem(event: Event): Event {
  return {
    ...event,
    id: event.id || event.eventId || '',
    visibility: (event.visibility || '').toString().toUpperCase(),
    accessStatus: (event.accessStatus ? event.accessStatus.toLowerCase() : 'none') as EventAccessStatus,
  };
}

/**
 * Normalizes paginated or legacy list responses into consistent state and pagination counters.
 */
export function normalizeEventPage(
  response: PagedResponse<Event> | Event[],
  page: number
): NormalizedEventPage {
  const rawList: Event[] = Array.isArray(response) ? response : (response.content ?? []);
  const events = rawList.map(normalizeEventItem);

  if (!Array.isArray(response) && response.totalElements !== undefined) {
    const totalPages = response.totalPages ?? 0;
    const hasMore = response.hasNext ?? (!response.last && page + 1 < totalPages);
    return {
      events,
      totalElements: response.totalElements,
      hasMore,
    };
  }

  return {
    events,
    totalElements: events.length,
    hasMore: false,
  };
}
