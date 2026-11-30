export interface User {
  id: string;
  email: string;
  displayName: string;
  createdAt: string;
  bio?: string;
  avatarUrl?: string;
}

export interface LoginPayload {
  email: string;
  password: string;
}

export interface RegisterPayload {
  email: string;
  password: string;
  displayName: string;
}

export interface AuthResponse {
  token: string;
  refreshToken?: string;
  user: User;
}

export interface CollaboratorPermissions {
  canUploadMedia?: boolean;
  canReviewMedia?: boolean;
  canReviewAccessRequests?: boolean;
  canDirectUpload?: boolean;
  canDeleteMedia?: boolean;
  canEditEventDetails?: boolean;
}

export interface AddCollaboratorPayload {
  userEmail: string;
  permissions?: CollaboratorPermissions;
  canUploadMedia?: boolean;
  canReviewMedia?: boolean;
  canReviewAccessRequests?: boolean;
  canDirectUpload?: boolean;
  canDeleteMedia?: boolean;
  canEditEventDetails?: boolean;
}

export interface UpdateCollaboratorPermissionsPayload {
  permissions: CollaboratorPermissions;
}

export interface EventCollaborator {
  userId: string;
  canUploadMedia?: boolean;
  canReviewMedia?: boolean;
  canReviewAccessRequests?: boolean;
  canDirectUpload?: boolean;
  canDeleteMedia?: boolean;
  canEditEventDetails?: boolean;
  addedAt?: string;
  addedByUserId?: string;
  email?: string;
  displayName?: string;
  avatarUrl?: string;
}

export type EventAccessStatus = 'owner' | 'collaborator' | 'approved' | 'pending' | 'rejected' | 'revoked' | 'expired' | 'none' | 'loading' | string;

export interface Event {
  id: string;
  eventId?: string;
  ownerUserId: string;
  title: string;
  description: string;
  eventDate: string;
  visibility: string;
  moderationEnabled: boolean;
  status: string;
  coverImageId?: string;
  createdAt: string;
  uploadPolicy?: string;
  moderationRequired?: boolean;
  requiresApproval?: boolean;
  accessStatus?: EventAccessStatus;
  message?: string;
  collaborators?: EventCollaborator[];
  pendingRequestsCount?: number;
}

export interface UpdateEventPayload {
  title: string;
  description?: string;
  eventDate: string;
  visibility: 'PUBLIC' | 'PROTECTED' | 'PRIVATE' | string;
  moderationEnabled: boolean;
}

export interface EventMediaUploadResponse {
  id: string;
  mediaId?: string;
  eventId: string;
  status: string;
  originalFileName?: string;
  mimeType?: string;
  sizeBytes?: number;
  uploadedAt?: string;
  message?: string;
}

export interface EventAccessRequest {
  id: string;
  eventId: string;
  userId: string;
  userDisplayName?: string;
  userEmail?: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'REVOKED';
  message?: string;
  requestedAt: string;
  reviewedAt?: string;
  approvalDuration?: string;
  accessExpiresAt?: string;
  reason?: string;
}

export interface AccessRequestResponse {
  id?: string;
  requestId: string;
  requesterUserId?: string;
  userId?: string;
  displayName?: string;
  avatarUrl?: string;
  eventId?: string;
  status: 'PENDING' | 'APPROVED' | 'REJECTED' | 'REVOKED';
  message?: string;
  requestedAt: string;
  approvalDuration?: string;
  accessExpiresAt?: string;
  reason?: string;
}

export interface AccessRequestsResponse {
  eventId: string;
  requests: AccessRequestResponse[];
}

export interface PaginatedResponse<T> {
  content: T[];
  totalElements?: number;
  totalPages?: number;
  size?: number;
  number?: number;
  last?: boolean;
  hasNext?: boolean;
}

export interface AccessStatusResponse {
  eventId?: string;
  userId?: string;
  status?: 'NO_ACCESS' | 'APPROVED' | 'PENDING' | 'REJECTED' | 'REVOKED' | string;
  accessStatus?: 'NO_ACCESS' | 'APPROVED' | 'PENDING' | 'REJECTED' | 'REVOKED' | string;
  hasAccess?: boolean;
  showRequestButton?: boolean | string;
  createdAt?: string;
  expiresAt?: string;
  rejectionReason?: string;
  revokedAt?: string;
  requiresApproval?: boolean;
  canUpload?: boolean;
  canView?: boolean;
  message?: string;
}

export interface EventPolicies {
  eventId: string;
  moderationRequired: boolean;
  allowedDomains?: string[];
  maxFileSize?: number;
  [key: string]: unknown;
}

export interface Gallery {
  id: string;
  ownerUserId: string;
  originalFileName: string;
  mimeType: string;
  sizeBytes: number;
  uploadedAt: string;
  visibility: string;
}

export interface MediaItem {
  id: string;
  originalFileName: string;
  mimeType: string;
  sizeBytes: number;
  type: string;
  checksumSha256: string;
  metadata: Record<string, unknown>;
  uploadedAt: string;
  deletedAt?: string;
}

export interface StorageUsage {
  totalBytesUsed: number;
  fileCount: number;
  breakdown: {
    imageBytes: number;
    videoBytes: number;
  };
  formatted: {
    totalFormatted: string;
    imageFormatted: string;
    videoFormatted: string;
  };
  message: string;
}

export interface TimelineGroup {
  type: string;
  groupType: string;
  label: string;
  date?: string;
  count: number;
  items: MediaItem[];
  page?: number;
  size?: number;
  totalElements?: number;
  hasMore?: boolean;
}

export interface TimelineResponse {
  view: string;
  groups: TimelineGroup[];
  totalGroups: number;
  page?: number;
  size?: number;
  hasMore?: boolean;
}

export interface GalleryMediaListResponse {
  count: number;
  items: MediaItem[];
  page?: number;
  size?: number;
  totalElements?: number;
  totalPages?: number;
  first?: boolean;
  last?: boolean;
  hasNext?: boolean;
}

export interface Notification {
  id: string;
  recipientUserId: string;
  type: string;
  payload: Record<string, unknown>;
  read: boolean;
  createdAt: string;
}

export interface NotificationListResponse {
  notifications: Notification[];
  unreadCount: number;
  total?: number;
}

export interface CostEstimateDTO {
  currentMonthData: {
    startDate: string;
    daysElapsed: number;
    estimatedGBDays: number;
    estimatedCost: number;
    projectedMonthlyTotal: number;
  };
  storageBreakdown: {
    images: { gbDays: number; cost: number };
    videos: { gbDays: number; cost: number };
  };
  costPerDay: number;
  ratePerGBDay: number;
  currency?: string;
  currencySymbol?: string;
}

export interface InvoiceDTO {
  id: string;
  invoiceId: string;
  userId: string;
  billingPeriod: {
    startDate: string;
    endDate: string;
  };
  storageMetrics: {
    imageGBDays: number;
    imageCost: number;
    videoGBDays: number;
    videoCost: number;
    totalGBDays: number;
  };
  charges: {
    storageRate: number;
    subtotal: number;
    taxRate: number;
    tax: number;
    totalAmount: number;
    currency?: string;
  };
  status: 'PENDING' | 'PAID' | 'OVERDUE';
  issuedDate: string;
  dueDate: string;
  paidDate: string | null;
  currency?: string;
  currencySymbol?: string;
}

export interface PaymentDTO {
  id: string;
  invoiceId: string;
  amount: number;
  status: 'SUCCESS' | 'FAILED' | 'PENDING';
  transactionDate?: string;
  createdAt?: string;
  paymentMethod?: string;
  stripeChargeId?: string;
  failureReason?: string;
}

export interface CheckoutSessionResponse {
  invoiceId: string;
  clientSecret: string;
  amount: number;
  currency: string;
}

export interface PaymentStatusResponse {
  status: string;
  paidDate?: string;
}

export interface PagedResponse<T> {
  content: T[];
  page?: {
    size: number;
    number: number;
    totalElements: number;
    totalPages: number;
  };
  totalElements?: number;
  totalPages?: number;
  number?: number;
  size?: number;
  isEmpty?: boolean;
  last?: boolean;
  hasNext?: boolean;
}
