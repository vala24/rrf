use url::Url;

pub fn allowed(raw: &str) -> bool {
    Url::parse(raw).is_ok_and(|u| matches!(u.scheme(), "http"|"https") && u.host().is_some() && u.username().is_empty() && u.password().is_none())
}
pub fn origin(raw: &str) -> Option<String> {
    let u = Url::parse(raw).ok()?;
    if u.scheme() != "https" || !allowed(raw) { return None; }
    Some(u.origin().ascii_serialization())
}
pub fn destination(raw: &str) -> Option<String> {
    let s = raw.trim();
    if s.is_empty() || s.len() > 8192 { return None; }
    if allowed(s) { return Some(Url::parse(s).ok()?.to_string()); }
    if s.contains("://") || s.starts_with("javascript:") || s.starts_with("data:") || s.starts_with("file:") { return None; }
    if !s.contains(char::is_whitespace) && (s.contains('.') || s.starts_with("localhost") || s.starts_with('[')) {
        let candidate = format!("https://{s}");
        if allowed(&candidate) { return Some(Url::parse(&candidate).ok()?.to_string()); }
    }
    let mut search = Url::parse("https://duckduckgo.com/").unwrap();
    search.query_pairs_mut().append_pair("q", s);
    Some(search.to_string())
}
#[cfg(test)]
mod tests {
    use super::*;
    #[test] fn origins() {
        assert_eq!(origin("https://EXAMPLE.com:443/a").as_deref(), Some("https://example.com"));
        assert_ne!(origin("https://example.com:8443"), origin("https://example.com"));
        assert!(origin("http://example.com").is_none());
        assert!(origin("https://user@evil.com").is_none());
        assert!(!allowed("file:///etc/passwd"));
        assert!(destination("javascript:alert(1)").is_none());
        assert_eq!(destination("example.com").unwrap(), "https://example.com/");
        assert!(destination("привет мир").unwrap().starts_with("https://duckduckgo.com/?q="));
    }
}
