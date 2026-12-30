CREATE TABLE IF NOT EXISTS users (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  username TEXT NOT NULL UNIQUE,
  password_hash TEXT NOT NULL,
  password_salt TEXT NOT NULL,
  recovery_hash TEXT NOT NULL,
  trusted INTEGER NOT NULL DEFAULT 0,
  banned INTEGER NOT NULL DEFAULT 0,
  display_name TEXT NOT NULL DEFAULT '',
  bio TEXT NOT NULL DEFAULT '',
  link TEXT NOT NULL DEFAULT '',
  avatar TEXT NOT NULL DEFAULT '',
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS sessions (
  token_hash TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL,
  expires_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS submissions (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL,
  name TEXT NOT NULL,
  url TEXT NOT NULL,
  package_name TEXT NOT NULL,
  category TEXT NOT NULL,
  note TEXT NOT NULL,
  description TEXT NOT NULL DEFAULT '',
  icon TEXT NOT NULL DEFAULT '',
  screenshots TEXT NOT NULL DEFAULT '[]',
  status TEXT NOT NULL DEFAULT 'pending',
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS blog_posts (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  user_id INTEGER NOT NULL,
  title TEXT NOT NULL,
  body TEXT NOT NULL,
  app_ids TEXT NOT NULL,
  status TEXT NOT NULL DEFAULT 'pending',
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS share_cards (
  id TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL,
  title TEXT NOT NULL,
  payload TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS app_votes (
  user_id INTEGER NOT NULL,
  app_id TEXT NOT NULL,
  PRIMARY KEY (user_id, app_id)
);
CREATE TABLE IF NOT EXISTS responses (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  kind TEXT NOT NULL,
  prompt_id TEXT NOT NULL,
  message TEXT NOT NULL,
  app_version TEXT NOT NULL,
  device_model TEXT NOT NULL,
  android_sdk INTEGER NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS rate_limits (
  bucket TEXT PRIMARY KEY,
  hits INTEGER NOT NULL,
  resets_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS request_votes (
  submission_id INTEGER NOT NULL,
  voter TEXT NOT NULL,
  PRIMARY KEY (submission_id, voter)
);
CREATE TABLE IF NOT EXISTS request_reports (
  submission_id INTEGER NOT NULL,
  voter TEXT NOT NULL,
  PRIMARY KEY (submission_id, voter)
);
CREATE TABLE IF NOT EXISTS images (
  id TEXT PRIMARY KEY,
  user_id INTEGER NOT NULL,
  type TEXT NOT NULL,
  data BLOB NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS settings (
  key TEXT PRIMARY KEY,
  value TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS request_comments (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  submission_id INTEGER NOT NULL,
  user_id INTEGER NOT NULL,
  body TEXT NOT NULL,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS request_owners (
  submission_id INTEGER PRIMARY KEY,
  voter TEXT NOT NULL
);
CREATE TABLE IF NOT EXISTS post_likes (
  post_id INTEGER NOT NULL,
  voter TEXT NOT NULL,
  PRIMARY KEY (post_id, voter)
);
CREATE TABLE IF NOT EXISTS request_approvals (
  submission_id INTEGER PRIMARY KEY,
  approved_at INTEGER NOT NULL
);
-- One answer per phone for each poll. The voter is a salted hash, never the phone's own id.
CREATE TABLE IF NOT EXISTS poll_votes (
  prompt_id TEXT NOT NULL,
  voter TEXT NOT NULL,
  choice TEXT NOT NULL,
  PRIMARY KEY (prompt_id, voter)
);
-- Private talks between one person and the owner. The voter is an account or a phone's salted hash.
CREATE TABLE IF NOT EXISTS dev_messages (
  id INTEGER PRIMARY KEY AUTOINCREMENT,
  voter TEXT NOT NULL,
  from_dev INTEGER NOT NULL,
  body TEXT NOT NULL,
  about TEXT NOT NULL DEFAULT '',
  phone TEXT NOT NULL DEFAULT '',
  seen INTEGER NOT NULL DEFAULT 0,
  created_at INTEGER NOT NULL
);
CREATE TABLE IF NOT EXISTS github_cache (
  path TEXT PRIMARY KEY,
  body TEXT NOT NULL,
  fetched_at INTEGER NOT NULL
);

CREATE INDEX IF NOT EXISTS idx_submissions_status_id ON submissions(status, id);
CREATE INDEX IF NOT EXISTS idx_submissions_user_id ON submissions(user_id, id);
CREATE INDEX IF NOT EXISTS idx_submissions_url ON submissions(url);
CREATE INDEX IF NOT EXISTS idx_request_votes_voter ON request_votes(voter, submission_id);
CREATE INDEX IF NOT EXISTS idx_request_owners_voter ON request_owners(voter, submission_id);
CREATE INDEX IF NOT EXISTS idx_request_reports_voter ON request_reports(voter, submission_id);
CREATE INDEX IF NOT EXISTS idx_request_comments_sub ON request_comments(submission_id);
CREATE INDEX IF NOT EXISTS idx_request_comments_user ON request_comments(user_id);
CREATE INDEX IF NOT EXISTS idx_blog_posts_status_id ON blog_posts(status, id);
CREATE INDEX IF NOT EXISTS idx_blog_posts_user_id ON blog_posts(user_id, id);
CREATE INDEX IF NOT EXISTS idx_post_likes_voter ON post_likes(voter, post_id);
CREATE INDEX IF NOT EXISTS idx_rate_limits_resets_at ON rate_limits(resets_at);
CREATE INDEX IF NOT EXISTS idx_dev_messages_voter ON dev_messages(voter, id);
CREATE INDEX IF NOT EXISTS idx_sessions_user_id ON sessions(user_id);
CREATE INDEX IF NOT EXISTS idx_share_cards_user_id ON share_cards(user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_app_votes_app_id ON app_votes(app_id);
CREATE INDEX IF NOT EXISTS idx_images_user_created ON images(user_id, created_at);
CREATE INDEX IF NOT EXISTS idx_github_cache_fetched_at ON github_cache(fetched_at);
