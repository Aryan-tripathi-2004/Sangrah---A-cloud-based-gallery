export interface StorageUsageSummaryResponse {
  usedBytes: number;
  limitBytes: number;
}

export interface BillingDashboardResponse {
  summary: {
    currentBillAccrued: number;
    accruedChangePctVsLastCycle: number;
    projectedBillEOM: number;
    activeStorageBytes: number;
    activeFileCount: number;
    dailyStorageCost: number;
  };
  trend: Array<{
    date: string;
    timestamp: string;
    uploadsBytes: number;
    deletionsBytes: number;
    netStorageBytes: number;
    cumulativeActiveStorageBytes: number;
    estimatedDailyCost: number;
  }>;
  storageBreakdown: Array<{
    domain: string;
    displayName: string;
    bytes: number;
    percentage: number;
    cost: number;
    fileCount: number;
    coversBytes?: number;
    coversCost?: number;
    coversCount?: number;
  }>;
  mediaTypeBreakdown: {
    imagesBytes: number;
    imagesPercentage: number;
    imagesCost: number;
    imagesCount: number;
    videosBytes: number;
    videosPercentage: number;
    videosCost: number;
    videosCount: number;
  };
  eventBreakdown: Array<{
    eventId: string;
    eventName: string;
    coverMediaId?: string;
    visibility?: string;
    coversSize: number;
    coversCost: number;
    coversCount: number;
    eventImagesSize: number;
    eventImagesCost: number;
    eventImagesCount: number;
    eventVideosSize: number;
    eventVideosCost: number;
    eventVideosCount: number;
    totalBill: number;
    totalSize: number;
    ownerSharePercent: number;
    collabSharePercent: number;
    guestSharePercent: number;
    ownerCost: number;
    collabCost: number;
    guestCost: number;
    contributors?: Array<{
      userId: string;
      displayName: string;
      avatarUrl?: string | null;
      role: string;
      fileCount: number;
      storageBytes: number;
      sharePercent: number;
      cost: number;
    }>;
  }>;
  billingRail: {
    storageRate: number;
    billableUsageGbDays: number;
    accruedCharges: number;
    estimatedEomTotal: number;
    currency?: string;
    currencySymbol?: string;
  };
  previousCycle: {
    amount: number;
    changePct: number;
    storageBytes: number;
    fileCount: number;
    periodLabel: string;
  };
  recentActivities: Array<{
    id: string;
    action: string;
    fileName: string;
    mediaType: string;
    category: string;
    entityName?: string;
    role: string;
    sizeBytes: number;
    timestamp: string;
    userDisplayName: string;
    userAvatarUrl?: string | null;
  }>;
}

export interface StorageExplorerOverviewResponse {
  deletedMediaBytes: number;
  deletedMediaFiles: number;
  uploadedMediaBytes: number;
  uploadedMediaFiles: number;
  netStorageChangeBytes: number;
  folderTree: {
    allStorageBytes: number;
    allStorageFiles: number;
    galleryBytes: number;
    galleryFiles: number;
    eventsBytes: number;
    eventsFiles: number;
    events: Array<{
      eventId: string;
      eventName: string;
      visibility?: string;
      totalBytes: number;
      fileCount: number;
    }>;
    profilePicturesBytes: number;
    profilePicturesFiles: number;
    deletedMediaBytes: number;
    deletedMediaFiles: number;
  };
}

export interface ExplorerMediaItemDTO {
  id: string;
  fileName: string;
  mediaType: string;
  classificationTag?: string;
  domain: string;
  originalLocation: string;
  sizeBytes: number;
  uploaderUserId?: string;
  uploaderName?: string;
  uploaderRole?: string;
  uploaderAvatarUrl?: string | null;
  deletedByUserId?: string;
  deletedByName?: string;
  deletedByAvatarUrl?: string | null;
  deletedAt?: string;
  uploadedAt?: string;
  canRestore: boolean;
  canPermanentlyDelete?: boolean;
  permanentlyDeleted?: boolean;
  permanentlyDeletedAt?: string | null;
  customTags: string[];
  mimeType?: string;
  entityRefId?: string;
  entityName?: string;
}

export interface ActivityLogResponse {
  summary: {
    totalUploadsCount: number;
    totalUploadsBytes: number;
    totalDeletionsCount: number;
    totalDeletionsFreedBytes: number;
    storageChangeBytes?: number;
    totalActionsCount?: number;
    galleryFilesCount: number;
    galleryFilesBytes: number;
    eventsActivitiesCount: number;
    eventsTotalBytes: number;
    profilePicturesCount: number;
    profilePicturesBytes: number;
    coverActivitiesCount?: number;
    coverActivitiesBytes?: number;
  };
  logs: Array<{
    id: string;
    action: string;
    fileName: string;
    mediaType: string;
    category: string;
    classificationTag?: string | null;
    eventOrAlbum: string;
    role: string;
    sizeDeltaBytes: number;
    storageChangeBytes?: number;
    timestamp: string;
    actorUserId?: string;
    actorName: string;
    actorAvatarUrl?: string | null;
    mediaId?: string;
    mediaPreviewIds?: string[];
    mediaAffectedCount?: number;
    details: string;
  }>;
  actors?: Array<{
    userId: string;
    displayName: string;
  }>;
  totalPages: number;
  totalElements: number;
  currentPage: number;
  pageSize?: number;
  hasMore?: boolean;
}

export interface UsageAnalyticsResponse {
  avgStorageBytes: number;
  peakStorageBytes: number;
  peakStorageDate: string;
  totalUploadsBytes: number;
  totalUploadsChangePct: number;
  totalDeletionsBytes: number;
  totalDeletionsChangePct: number;
  trend: Array<{
    date: string;
    timestamp: string;
    activeStorageBytes: number;
    uploadsBytes: number;
    deletionsBytes: number;
    estimatedCost: number;
    activeFileCount?: number;
  }>;
  mediaTypeUsage: {
    videosBytes: number;
    videosPercentage: number;
    imagesBytes: number;
    imagesPercentage: number;
  };
  contributors: Array<{
    contributorUserId: string;
    contributorName: string;
    contributorAvatarUrl?: string | null;
    role: string;
    fileCount: number;
    storageBytes: number;
    sharePercentage: number;
    cost: number;
  }>;
}

export interface UserBillingSettingsDTO {
  id: string;
  userId: string;
  stripeCustomerId?: string;
  totalPaidAllTime: number;
  outstandingBalance: number;
  autoPayEnabled: boolean;
  invoiceEmail: boolean;
  costAlertThreshold: number;
  createdAt?: string;
  updatedAt?: string;

  // Tab 1: Plan & Usage
  planName: string;
  planStatus: string;
  freeTierBytes: number;
  storageRatePerGbDay: number;
  minBillingDays: number;
  currency?: string;
  currencySymbol?: string;

  // Tab 2: Payment Methods
  paymentMethods: Array<{
    id: string;
    stripePaymentMethodId?: string;
    type: string;
    brand: string;
    last4Digits?: string;
    upiId?: string;
    expiryMonth?: number;
    expiryYear?: number;
    isDefault: boolean;
    addedDate?: string;
  }>;

  // Tab 3: Billing Alerts
  storageUsageAlertEnabled: boolean;
  storageUsageAlertThresholdPercent: number;
  estimatedBillAlertEnabled: boolean;
  estimatedBillAlertThreshold: number;
  invoiceAlertEnabled: boolean;
  emailAlertsEnabled: boolean;
  inAppAlertsEnabled: boolean;
  alertEmail?: string;

  // Tab 4: Invoice Preferences
  emailDeliveryEnabled: boolean;
  inAppDeliveryEnabled: boolean;
  deliveryEmail?: string;
  generationSchedule: string;
  customGenerationDay: number;
  includeStorageSummary: boolean;
  includeDailyUsage: boolean;
  includeEventBreakdown: boolean;
  includeCostAndTaxes: boolean;
  includeContributorBreakdown: boolean;
  includeFileCountSummary: boolean;
  preferredFormat: string;

  // Tab 5: Cost Controls
  monthlySpendLimitEnabled: boolean;
  monthlySpendLimit: number;
  storageLimitEnabled: boolean;
  storageLimitBytes: number;
  actionOnLimit: string;
  autoDeletionEnabled: boolean;
  excludeEventCovers: boolean;
  excludeProfilePictures: boolean;
  excludePinnedItems: boolean;
  autoDeleteOlderThanDays: number;
}

export interface StripeConfigResponse {
  stripePublishableKey: string;
  stripeConfigured: boolean;
  message?: string;
  currency?: string;
  currencySymbol?: string;
  storageRatePerGbDay?: number;
}
