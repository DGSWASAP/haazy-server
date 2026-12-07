-- MariaDB. Apply after both board tables exist. See docs/board-list-indexes.md.
CREATE INDEX IF NOT EXISTS idx_community_posts_created_id
    ON community_posts (created_at, id) ALGORITHM=INPLACE LOCK=NONE;

CREATE INDEX IF NOT EXISTS idx_lost_items_created_id
    ON lost_items (created_at, id) ALGORITHM=INPLACE LOCK=NONE;
