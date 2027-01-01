//! The install plan and the byte accounting behind the progress screen.
//!
//! The bytes themselves are moved by the platform (the Android app streams them
//! with the system HTTP client), but every number the user sees is computed here:
//! the plan totals, the per-task counts, and the overall percentage. That keeps
//! the arithmetic testable on the host, where it can actually be checked.

use serde::{Deserialize, Serialize};

use sindbad_manifest::assets::{object_path, AssetIndexFile};
use sindbad_manifest::rules::RuleContext;
use sindbad_manifest::{resolve_libraries, VersionJson};

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadTask {
    pub id: String,
    pub url: String,
    /// Relative to the instance's game directory.
    pub path: String,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub sha1: Option<String>,
    /// 0 when the metadata did not say. The session still counts what arrives.
    pub size: u64,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct DownloadPlan {
    pub tasks: Vec<DownloadTask>,
    pub total_bytes: u64,
}

impl DownloadPlan {
    pub fn new(tasks: Vec<DownloadTask>) -> Self {
        let total_bytes = tasks.iter().map(|task| task.size).sum();
        Self { tasks, total_bytes }
    }

    pub fn len(&self) -> usize {
        self.tasks.len()
    }

    pub fn is_empty(&self) -> bool {
        self.tasks.is_empty()
    }
}

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum TaskStatus {
    Pending,
    Running,
    Done,
    Failed,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct TaskState {
    pub id: String,
    pub status: TaskStatus,
    pub done_bytes: u64,
    pub total_bytes: u64,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub message: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Progress {
    pub bytes_done: u64,
    pub bytes_total: u64,
    /// Hundredths of a percent (0..=10000). Integers cross the JNI boundary
    /// without the rounding surprises a float would bring.
    pub percent_bp: u32,
    pub tasks_done: usize,
    pub tasks_total: usize,
    pub tasks_failed: usize,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub current: Option<String>,
    pub finished: bool,
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub enum DownloadError {
    UnknownTask(String),
    TaskAlreadyFinished(String),
}

impl std::fmt::Display for DownloadError {
    fn fmt(&self, f: &mut std::fmt::Formatter<'_>) -> std::fmt::Result {
        match self {
            DownloadError::UnknownTask(id) => write!(f, "unknown download task: {id}"),
            DownloadError::TaskAlreadyFinished(id) => write!(f, "task already finished: {id}"),
        }
    }
}

impl std::error::Error for DownloadError {}

/// One install's worth of progress. Created from a plan, then fed byte counts as
/// the platform streams each file.
#[derive(Debug, Clone)]
pub struct InstallSession {
    plan: DownloadPlan,
    states: Vec<TaskState>,
}

impl InstallSession {
    pub fn new(plan: DownloadPlan) -> Self {
        let states = plan
            .tasks
            .iter()
            .map(|task| TaskState {
                id: task.id.clone(),
                status: TaskStatus::Pending,
                done_bytes: 0,
                total_bytes: task.size,
                message: None,
            })
            .collect();
        Self { plan, states }
    }

    pub fn plan(&self) -> &DownloadPlan {
        &self.plan
    }

    pub fn task(&self, id: &str) -> Option<&DownloadTask> {
        self.plan.tasks.iter().find(|task| task.id == id)
    }

    fn index_of(&self, id: &str) -> Result<usize, DownloadError> {
        self.plan
            .tasks
            .iter()
            .position(|task| task.id == id)
            .ok_or_else(|| DownloadError::UnknownTask(id.to_string()))
    }

    pub fn start(&mut self, id: &str) -> Result<(), DownloadError> {
        let index = self.index_of(id)?;
        if matches!(
            self.states[index].status,
            TaskStatus::Done | TaskStatus::Failed
        ) {
            return Err(DownloadError::TaskAlreadyFinished(id.to_string()));
        }
        self.states[index].status = TaskStatus::Running;
        Ok(())
    }

    /// Add delivered bytes. A task never reports more than its declared size, so
    /// a server that sends a longer body cannot push the bar past 100%.
    pub fn add_bytes(&mut self, id: &str, bytes: u64) -> Result<(), DownloadError> {
        let index = self.index_of(id)?;
        let state = &mut self.states[index];
        if matches!(state.status, TaskStatus::Done | TaskStatus::Failed) {
            return Err(DownloadError::TaskAlreadyFinished(id.to_string()));
        }
        state.status = TaskStatus::Running;
        state.done_bytes = state.done_bytes.saturating_add(bytes);
        if state.total_bytes > 0 && state.done_bytes > state.total_bytes {
            state.done_bytes = state.total_bytes;
        }
        Ok(())
    }

    /// A task whose size the metadata did not give learns it from the response.
    pub fn set_size(&mut self, id: &str, size: u64) -> Result<(), DownloadError> {
        let index = self.index_of(id)?;
        let state = &mut self.states[index];
        state.total_bytes = size;
        if let Some(task) = self.plan.tasks.get_mut(index) {
            task.size = size;
        }
        self.plan.total_bytes = self.plan.tasks.iter().map(|task| task.size).sum();
        Ok(())
    }

    pub fn finish(&mut self, id: &str) -> Result<(), DownloadError> {
        let index = self.index_of(id)?;
        let state = &mut self.states[index];
        if state.total_bytes > 0 {
            state.done_bytes = state.total_bytes;
        }
        state.status = TaskStatus::Done;
        state.message = None;
        Ok(())
    }

    pub fn fail(&mut self, id: &str, message: &str) -> Result<(), DownloadError> {
        let index = self.index_of(id)?;
        let state = &mut self.states[index];
        state.status = TaskStatus::Failed;
        state.message = Some(message.to_string());
        Ok(())
    }

    pub fn task_states(&self) -> &[TaskState] {
        &self.states
    }

    pub fn progress(&self) -> Progress {
        let bytes_done: u64 = self.states.iter().map(|state| state.done_bytes).sum();
        let bytes_total: u64 = self.states.iter().map(|state| state.total_bytes).sum();
        let tasks_done = self
            .states
            .iter()
            .filter(|state| state.status == TaskStatus::Done)
            .count();
        let tasks_failed = self
            .states
            .iter()
            .filter(|state| state.status == TaskStatus::Failed)
            .count();
        let current = self
            .states
            .iter()
            .find(|state| state.status == TaskStatus::Running)
            .map(|state| state.id.clone());
        let percent_bp = if bytes_total == 0 {
            if tasks_done == self.states.len() && !self.states.is_empty() {
                10_000
            } else {
                0
            }
        } else {
            let bp = (bytes_done as u128 * 10_000u128) / bytes_total as u128;
            bp.min(10_000) as u32
        };
        Progress {
            bytes_done,
            bytes_total,
            percent_bp,
            tasks_done,
            tasks_total: self.states.len(),
            tasks_failed,
            current,
            finished: tasks_done == self.states.len() && !self.states.is_empty(),
        }
    }
}

/// Build the full install plan for one version: the client jar, every library
/// the rules allow, the asset index, and every asset object.
pub fn plan_for_version(
    version: &VersionJson,
    ctx: &RuleContext,
    asset_index: Option<&AssetIndexFile>,
) -> DownloadPlan {
    let mut tasks = Vec::new();

    if let Some(client) = version.downloads.as_ref().and_then(|d| d.client.as_ref()) {
        tasks.push(DownloadTask {
            id: format!("client:{}", version.id),
            url: client.url.clone(),
            path: format!("versions/{}/{}.jar", version.id, version.id),
            sha1: client.sha1.clone(),
            size: client.size.unwrap_or(0),
        });
    }

    if let Some(index) = &version.asset_index {
        tasks.push(DownloadTask {
            id: format!("asset-index:{}", index.id),
            url: index.url.clone(),
            path: format!("assets/indexes/{}.json", index.id),
            sha1: index.sha1.clone(),
            size: index.size.unwrap_or(0),
        });
    }

    for library in resolve_libraries(version, ctx) {
        tasks.push(DownloadTask {
            id: format!("library:{}", library.name),
            url: library.url.clone(),
            path: format!("libraries/{}", library.path),
            sha1: library.sha1.clone(),
            size: library.size.unwrap_or(0),
        });
    }

    if let Some(index) = asset_index {
        for (name, object) in &index.objects {
            let Some(relative) = object_path(&object.hash) else {
                continue;
            };
            tasks.push(DownloadTask {
                id: format!("asset:{name}"),
                url: format!(
                    "{}{}",
                    sindbad_manifest::version::DEFAULT_ASSETS_URL,
                    relative
                ),
                path: format!("assets/{relative}"),
                sha1: Some(object.hash.clone()),
                size: object.size,
            });
        }
    }

    DownloadPlan::new(tasks)
}

/// Human-readable size. Binary units, because that is what every Minecraft
/// launcher shows, and two decimals so a running count visibly moves.
pub fn format_bytes(bytes: u64) -> String {
    const KIB: f64 = 1024.0;
    const MIB: f64 = KIB * 1024.0;
    const GIB: f64 = MIB * 1024.0;
    let bytes_f = bytes as f64;
    if bytes_f >= GIB {
        format!("{:.2} GB", bytes_f / GIB)
    } else if bytes_f >= MIB {
        format!("{:.2} MB", bytes_f / MIB)
    } else if bytes_f >= KIB {
        format!("{:.1} KB", bytes_f / KIB)
    } else {
        format!("{bytes} B")
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn task(id: &str, size: u64) -> DownloadTask {
        DownloadTask {
            id: id.to_string(),
            url: format!("https://example.invalid/{id}"),
            path: format!("files/{id}"),
            sha1: None,
            size,
        }
    }

    #[test]
    fn a_plan_sums_its_task_sizes() {
        let plan = DownloadPlan::new(vec![task("a", 100), task("b", 250), task("c", 1)]);
        assert_eq!(plan.total_bytes, 351);
        assert_eq!(plan.len(), 3);
    }

    #[test]
    fn bytes_accumulate_per_task_and_overall() {
        let mut session = InstallSession::new(DownloadPlan::new(vec![
            task("client", 1000),
            task("lib", 500),
        ]));
        session.start("client").unwrap();
        session.add_bytes("client", 400).unwrap();
        let progress = session.progress();
        assert_eq!(progress.bytes_done, 400);
        assert_eq!(progress.bytes_total, 1500);
        assert_eq!(progress.percent_bp, 2666);
        assert_eq!(progress.current.as_deref(), Some("client"));
        assert!(!progress.finished);

        session.finish("client").unwrap();
        session.start("lib").unwrap();
        session.add_bytes("lib", 500).unwrap();
        session.finish("lib").unwrap();
        let progress = session.progress();
        assert_eq!(progress.percent_bp, 10_000);
        assert_eq!(progress.tasks_done, 2);
        assert!(progress.finished);
    }

    #[test]
    fn a_task_never_counts_more_bytes_than_it_declared() {
        let mut session = InstallSession::new(DownloadPlan::new(vec![task("a", 100)]));
        session.add_bytes("a", 1000).unwrap();
        assert_eq!(session.progress().bytes_done, 100);
        assert_eq!(session.progress().percent_bp, 10_000);
    }

    #[test]
    fn a_failed_task_keeps_the_rest_moving_and_is_counted() {
        let mut session = InstallSession::new(DownloadPlan::new(vec![task("a", 10), task("b", 10)]));
        session.fail("a", "connection reset").unwrap();
        session.finish("b").unwrap();
        let progress = session.progress();
        assert_eq!(progress.tasks_failed, 1);
        assert_eq!(progress.tasks_done, 1);
        assert!(!progress.finished);
        assert_eq!(session.task_states()[0].message.as_deref(), Some("connection reset"));
    }

    #[test]
    fn a_finished_task_refuses_more_bytes() {
        let mut session = InstallSession::new(DownloadPlan::new(vec![task("a", 10)]));
        session.finish("a").unwrap();
        assert_eq!(
            session.add_bytes("a", 1).unwrap_err(),
            DownloadError::TaskAlreadyFinished("a".to_string())
        );
        assert_eq!(
            session.start("nope").unwrap_err(),
            DownloadError::UnknownTask("nope".to_string())
        );
    }

    #[test]
    fn an_unknown_size_is_learned_from_the_response() {
        let mut session = InstallSession::new(DownloadPlan::new(vec![task("a", 0)]));
        assert_eq!(session.progress().percent_bp, 0);
        session.set_size("a", 2048).unwrap();
        session.add_bytes("a", 1024).unwrap();
        assert_eq!(session.progress().bytes_total, 2048);
        assert_eq!(session.progress().percent_bp, 5000);
    }

    #[test]
    fn sizes_read_the_way_a_launcher_shows_them() {
        assert_eq!(format_bytes(0), "0 B");
        assert_eq!(format_bytes(512), "512 B");
        assert_eq!(format_bytes(1536), "1.5 KB");
        assert_eq!(format_bytes(182_760_000), "174.29 MB");
        assert_eq!(format_bytes(607_459_000), "579.32 MB");
    }
}
