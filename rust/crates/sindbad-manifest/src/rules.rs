//! Mojang's rule lists. A library or an argument carries a list of rules; the
//! last rule that matches decides, and a list with no matching rule disallows.

use serde::{Deserialize, Serialize};
use std::collections::BTreeMap;

#[derive(Debug, Clone, Copy, PartialEq, Eq, Serialize, Deserialize)]
#[serde(rename_all = "lowercase")]
pub enum RuleAction {
    Allow,
    Disallow,
}

#[derive(Debug, Clone, Default, PartialEq, Eq, Serialize, Deserialize)]
pub struct OsRule {
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub name: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub version: Option<String>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub arch: Option<String>,
}

#[derive(Debug, Clone, PartialEq, Eq, Serialize, Deserialize)]
pub struct Rule {
    pub action: RuleAction,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub os: Option<OsRule>,
    #[serde(default, skip_serializing_if = "Option::is_none")]
    pub features: Option<BTreeMap<String, bool>>,
}

/// What the launcher is running on. Android reports itself as `linux` to the
/// game, so that is what the rules are evaluated against.
#[derive(Debug, Clone, PartialEq, Eq)]
pub struct RuleContext {
    pub os_name: String,
    pub os_version: String,
    pub arch: String,
    pub features: BTreeMap<String, bool>,
}

impl Default for RuleContext {
    fn default() -> Self {
        Self::android("aarch64")
    }
}

impl RuleContext {
    /// `arch` is the JVM's `os.arch` name (`aarch64`, `arm`, `x86_64`, `x86`).
    pub fn android(arch: &str) -> Self {
        Self {
            os_name: "linux".to_string(),
            os_version: String::new(),
            arch: arch.to_string(),
            features: BTreeMap::new(),
        }
    }

    pub fn with_feature(mut self, name: &str, value: bool) -> Self {
        self.features.insert(name.to_string(), value);
        self
    }

    fn matches(&self, rule: &Rule) -> bool {
        if let Some(os) = &rule.os {
            if let Some(name) = &os.name {
                if !name.eq_ignore_ascii_case(&self.os_name) {
                    return false;
                }
            }
            if let Some(arch) = &os.arch {
                if !arch.eq_ignore_ascii_case(&self.arch) {
                    return false;
                }
            }
            if let Some(version) = &os.version {
                if !version_matches(version, &self.os_version) {
                    return false;
                }
            }
        }
        if let Some(features) = &rule.features {
            for (name, wanted) in features {
                let actual = self.features.get(name).copied().unwrap_or(false);
                if actual != *wanted {
                    return false;
                }
            }
        }
        true
    }
}

/// A plain regex-free check: Mojang writes versions as regular expressions such
/// as `^10\.`. Supporting the anchored-prefix form covers every rule in the
/// published metadata; anything fancier is treated as a plain equality test.
fn version_matches(pattern: &str, actual: &str) -> bool {
    let pattern = pattern.trim();
    if let Some(prefix) = pattern.strip_prefix('^') {
        let prefix = prefix.strip_suffix('$').unwrap_or(prefix);
        let prefix = prefix.replace("\\.", ".");
        return actual.starts_with(&prefix);
    }
    pattern == actual
}

/// `rules` absent or empty means allowed.
pub fn allowed(rules: &Option<Vec<Rule>>, ctx: &RuleContext) -> bool {
    match rules {
        None => true,
        Some(list) if list.is_empty() => true,
        Some(list) => {
            let mut result = false;
            for rule in list {
                if ctx.matches(rule) {
                    result = rule.action == RuleAction::Allow;
                }
            }
            result
        }
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn rule(action: RuleAction, os: Option<&str>) -> Rule {
        Rule {
            action,
            os: os.map(|name| OsRule {
                name: Some(name.to_string()),
                version: None,
                arch: None,
            }),
            features: None,
        }
    }

    #[test]
    fn no_rules_means_allowed() {
        let ctx = RuleContext::android("aarch64");
        assert!(allowed(&None, &ctx));
        assert!(allowed(&Some(Vec::new()), &ctx));
    }

    #[test]
    fn a_windows_only_library_is_skipped_on_android() {
        let ctx = RuleContext::android("aarch64");
        let rules = Some(vec![rule(RuleAction::Allow, Some("windows"))]);
        assert!(!allowed(&rules, &ctx));
    }

    #[test]
    fn an_allow_linux_rule_keeps_the_library() {
        let ctx = RuleContext::android("aarch64");
        let rules = Some(vec![rule(RuleAction::Allow, Some("linux"))]);
        assert!(allowed(&rules, &ctx));
    }

    #[test]
    fn the_last_matching_rule_wins() {
        let ctx = RuleContext::android("aarch64");
        let rules = Some(vec![
            rule(RuleAction::Allow, Some("linux")),
            rule(RuleAction::Disallow, Some("linux")),
        ]);
        assert!(!allowed(&rules, &ctx));
    }

    #[test]
    fn a_disallow_everything_rule_can_be_narrowed_by_a_later_allow() {
        let ctx = RuleContext::android("aarch64");
        let rules = Some(vec![
            rule(RuleAction::Disallow, None),
            rule(RuleAction::Allow, Some("linux")),
        ]);
        assert!(allowed(&rules, &ctx));
    }

    #[test]
    fn features_must_match_exactly() {
        let ctx = RuleContext::android("aarch64").with_feature("has_custom_resolution", true);
        let rules = Some(vec![Rule {
            action: RuleAction::Allow,
            os: None,
            features: Some(BTreeMap::from([("has_custom_resolution".to_string(), true)])),
        }]);
        assert!(allowed(&rules, &ctx));

        let rules_without = Some(vec![Rule {
            action: RuleAction::Allow,
            os: None,
            features: Some(BTreeMap::from([("is_demo_user".to_string(), true)])),
        }]);
        assert!(!allowed(&rules_without, &ctx));
    }

    #[test]
    fn arch_rules_pick_the_right_side() {
        let arm = RuleContext::android("aarch64");
        let rules = Some(vec![Rule {
            action: RuleAction::Allow,
            os: Some(OsRule {
                name: Some("linux".to_string()),
                version: None,
                arch: Some("x86_64".to_string()),
            }),
            features: None,
        }]);
        assert!(!allowed(&rules, &arm));
        assert!(allowed(&rules, &RuleContext::android("x86_64")));
    }
}
