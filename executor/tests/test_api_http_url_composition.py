"""HTTP target composition: environment base join + absolute-scheme override."""
from api_runner import compose_http_url


def test_path_segment_joins_env_base():
    assert compose_http_url("https://api.example.com/", "/orders/1") == "https://api.example.com/orders/1"
    assert compose_http_url("http://127.0.0.1:8080", "health") == "http://127.0.0.1:8080/health"


def test_absolute_url_overrides_base_and_keeps_https_scheme():
    assert compose_http_url("http://127.0.0.1:8080", "https://third.example/v1") == "https://third.example/v1"
    assert compose_http_url("https://env.example", "http://plain.example/x") == "http://plain.example/x"


def test_uppercase_scheme_recognized():
    assert compose_http_url("https://a", "HTTPS://B/x") == "HTTPS://B/x"


def test_no_base_falls_back_to_raw_path():
    assert compose_http_url("", "/plain") == "/plain"
    assert compose_http_url(None, "https://only.example") == "https://only.example"
