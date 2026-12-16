CREATE INDEX idx_lifecycle_actions_distribution
ON LIFECYCLE_ACTIONS (distributionId, lastUpdated, id);
