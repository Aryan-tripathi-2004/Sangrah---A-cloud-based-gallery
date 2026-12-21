export interface User {
  id: string;
  email: string;
  displayName: string;
  username?: string;
  createdAt: string;
  bio?: string;
  avatarUrl?: string;
  isProfilePublic?: boolean;
  status?: 'ACTIVE' | 'PENDING_DELETION' | string;
  deletionRequestedAt?: string;
  scheduledPurgeAt?: string;
}

export interface UsernameAvailabilityResponse {
  username: string;
  available: boolean;
  reason?: string;
}

export interface PublicProfileResponse {
  userId?: string | null;
  username: string;
  displayName?: string | null;
  bio?: string | null;
  avatarUrl?: string | null;
  isProfilePublic: boolean;
}

export interface ChangePasswordPayload {
  currentPassword: string;
  newPassword: string;
}

export interface LoginPayload {
  email: string;
  password: string;
}

export interface RegisterPayload {
  email: string;
  password: string;
  displayName: string;
  username: string;
}

export interface AuthResponse {
  token: string;
  refreshToken?: string;
  user: User;
  recoveryRequired?: boolean;
  scheduledPurgeAt?: string;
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
  ownerDisplayName?: string;
  ownerUsername?: string;
  title: string;
  description?: string | null;
  eventDate?: string | null;
  visibility: string;
  moderationEnabled: boolean;
  activityVisibility?: 'OWNER_ONLY' | 'OWNER_AND_COLLABORATORS' | 'EVERYONE_WITH_ACCESS' | string;
  status: string;
  coverImageId?: string;
  createdAt: string;
  deletedAt?: string | null;
  scheduledPurgeAt?: string | null;
  mediaCount?: number;
  photoCount?: number;
  videoCount?: number;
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
  description?: string | null;
  eventDate?: string | null;
  visibility: 'PUBLIC' | 'PROTECTED' | 'PRIVATE' | string;
  moderationEnabled?: boolean;
  activityVisibility?: 'OWNER_ONLY' | 'OWNER_AND_COLLABORATORS' | 'EVERYONE_WITH_ACCESS' | string;
}

export interface CreateEventPayload {
  title: string;
  description?: string | null;
  eventDate?: string | null;
  visibility: 'PUBLIC' | 'PROTECTED' | 'PRIVATE';
  moderationEnabled?: boolean;
}

export interface EventParticipant {
  userId: string;
  email?: string;
  displayName?: string;
  username?: string;
  avatarUrl?: string;
  role: 'OWNER' | 'COLLABORATOR' | 'GUEST' | string;
  permissions?: string[];
}

export interface EventParticipantsResponse {
  eventId?: string;
  participants?: EventParticipant[];
  content?: EventParticipant[];
  page?: number;
  size?: number;
  totalElements?: number;
  totalPages?: number;
  hasNext?: boolean;
}

export interface EventActivityItem {
  id: string;
  eventId: string;
  eventTitle?: string;
  actorUserId?: string;
  actorName?: string;
  actorAvatarUrl?: string;
  actorRole?: string;
  actionType: string;
  details?: string;
  mediaId?: string;
  fileName?: string;
  mediaType?: string;
  sizeBytes?: number;
  signedSizeDeltaBytes?: number;
  timestamp: string;
}

export interface RequestsSummary {
  pendingAccessCount: number;
  pendingMediaCount: number;
  totalPending: number;
  processedCount: number;
}

export interface PendingAccessRequestItem {
  requestId: string;
  eventId: string;
  eventTitle: string;
  requesterUserId: string;
  requesterName: string;
  requesterEmail?: string;
  requesterUsername?: string;
  requesterAvatarUrl?: string;
  message?: string;
  requestedAt: string;
}

export interface PendingMediaItem {
  mediaId: string;
  fileName: string;
  mimeType: string;
  mediaType: string;
  uploadedAt: string;
}

export interface PendingMediaUploaderGroup {
  eventId: string;
  eventTitle: string;
  uploaderUserId: string;
  uploaderName: string;
  uploaderAvatarUrl?: string;
  count: number;
  items: PendingMediaItem[];
}

export interface ProcessedRequestItem {
  id: string;
  kind: 'ACCESS' | 'MEDIA' | string;
  eventId: string;
  eventTitle: string;
  targetUserId?: string;
  targetUserName?: string;
  fileName?: string;
  status: 'APPROVED' | 'REJECTED' | 'REVOKED' | string;
  rejectionReason?: string;
  decidedAt: string;
  decidedByUserId?: string;
}

export interface ChunkUploadInitPayload {
  originalFileName: string;
  declaredMimeType?: string;
  declaredSizeBytes: number;
}

export interface ChunkUploadSessionResponse {
  sessionId: string;
  status: 'INITIATED' | 'UPLOADING' | 'COMPLETED' | 'ABORTED' | string;
  chunkSizeBytes: number;
  totalChunks: number;
  uploadedChunks: number[];
  declaredSizeBytes: number;
  originalFileName: string;
  expiresAt?: string;
  batchId?: string;
}

export interface EventMediaPayloadItem {
  id?: string;
  mediaId?: string;
  originalFileName?: string;
  fileName?: string;
  mimeType?: string;
  mime_type?: string;
  mediaType?: string;
  sizeBytes?: number;
  status?: 'PENDING' | 'APPROVED' | 'REJECTED';
  uploadedAt?: string;
  uploaderUserId?: string;
  uploaderId?: string;
  uploaderName?: string;
  uploaderAvatarUrl?: string;
}

export interface EventMediaListResponse {
  media?: EventMediaPayloadItem[];
  pendingCount?: number;
  approvedCount?: number;
  rejectedCount?: number;
  totalElements?: number;
  hasMore?: boolean;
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

export interface UserEventMediaItem {
  id: string;
  mediaId: string;
  eventId: string;
  eventTitle?: string;
  eventVisibility?: 'PUBLIC' | 'PROTECTED' | 'PRIVATE' | string;
  uploaderId?: string;
  fileName: string;
  mimeType?: string;
  mediaType?: 'IMAGE' | 'VIDEO' | string;
  sizeBytes?: number;
  uploadedAt?: string;
}

export interface UserEventMediaListResponse {
  items: UserEventMediaItem[];
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
  hasMore: boolean;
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
  page?: number;
  size?: number;
  totalElements?: number;
  totalPages?: number;
  hasMore?: boolean;
  pendingCount?: number;
  approvedCount?: number;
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
  type: 'IMAGE' | 'VIDEO' | string;
  checksumSha256: string;
  metadata: Record<string, unknown>;
  uploadedAt: string;
  deletedAt?: string | null;
  permanentlyDeletedAt?: string | null;
  visibilityStatus?: string;
  description?: string | null;
  isFavorite?: boolean;
  tags?: string[];
}

export interface GalleryCountsResponse {
  photos: number;
  videos: number;
  favorites: number;
  trash: number;
  totalActive: number;
}

export interface QuotaResponse {
  message?: string;
  limitBytes: number;
  usedBytes: number;
  deprecated?: boolean;
  useInstead?: string;
}

export interface StorageUsage {
  totalBytesUsed: number;
  fileCount: number;
  limitBytes?: number;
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

export type NotificationCategory =
  | 'EVENT_UPDATES'
  | 'ACCESS_REQUESTS'
  | 'MEDIA_UPLOADS'
  | 'BILLING_PAYMENTS'
  | 'ACCOUNT_SECURITY';

export interface NotificationPayload {
  title?: string;
  message?: string;
  eventId?: string;
  eventTitle?: string;
  actorName?: string;
  requesterEmail?: string;
  invoiceId?: string;
  amountDisplay?: string;
  dueInfo?: string;
  actionUrl?: string;
  previewMediaIds?: string[];
  [key: string]: unknown;
}

export interface Notification {
  id: string;
  recipientUserId: string;
  type: string;
  category?: NotificationCategory | string;
  payload: NotificationPayload;
  read: boolean;
  createdAt: string;
  readAt?: string | null;
}

export interface NotificationCountsResponse {
  totalCount: number;
  unreadCount: number;
  categoryTotalCounts: Record<string, number>;
  categoryUnreadCounts: Record<string, number>;
}

export interface NotificationPreferences {
  inAppEnabled: boolean;
  emailEnabled: boolean;
}

export interface NotificationListResponse {
  notifications: Notification[];
  unreadCount: number;
  totalCount?: number;
  total?: number;
  page?: number;
  size?: number;
  totalPages?: number;
  hasMore?: boolean;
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
