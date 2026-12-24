using System;
using System.Collections.Generic;
using System.Diagnostics;
using System.IO;
using System.Linq;
using System.Text;
using System.Threading.Tasks;
using System.Web.Script.Serialization;
using System.Windows.Forms;
using Microsoft.Web.WebView2.Core;
using Microsoft.Web.WebView2.WinForms;
using Timer = System.Windows.Forms.Timer;

namespace MetroWv2Helper
{
    static class Program
    {
        private static string? _outputPath;
        private static string _provider = "youtube";
        private static string? _loginUrl;
        private static string? _profile;
        private static bool _renew;

        [STAThread]
        static void Main(string[] args)
        {
            // Parse arguments
            for (int i = 0; i < args.Length; i++)
            {
                if (args[i] == "--output" && i + 1 < args.Length)
                {
                    _outputPath = args[i + 1];
                }
                else if (args[i] == "--login-url" && i + 1 < args.Length)
                {
                    var uri = new Uri(args[i + 1]);
                    if (uri.Scheme != "https" || (uri.Host != "music.youtube.com" && uri.Host != "www.youtube.com" && uri.Host != "accounts.google.com"))
                        throw new ArgumentException("Unsupported login URL");
                    _loginUrl = uri.AbsoluteUri;
                }
                else if (args[i] == "--provider" && i + 1 < args.Length)
                {
                    _provider = args[i + 1].ToLowerInvariant();
                }
                else if (args[i] == "--profile" && i + 1 < args.Length)
                {
                    _profile = Path.GetFullPath(args[i + 1]);
                }
                else if (args[i] == "--renew")
                {
                    _renew = true;
                }
            }

            if (_renew && (_profile == null || !Directory.Exists(_profile))) throw new ArgumentException("No sign-in to renew");

            Application.EnableVisualStyles();
            Application.SetCompatibleTextRenderingDefault(false);
            Application.Run(new LoginForm(_outputPath, _provider, _loginUrl, _profile, _renew));
        }
    }

    public class LoginForm : Form
    {
        private WebView2 _webView;
        private readonly string? _outputPath;
        private string _provider;
        private readonly string? _loginUrl;
        private readonly LoginCompletion _completion = new();
        private readonly Timer _extractionTimer = new() { Interval = 500 };
        private bool _extracting;
        private string? _userDataFolder;

        // The browser that signed in is kept here, because only it can renew the cookies YouTube replaces all the time.
        private readonly string? _profile;

        // Reads the cookies again from the kept browser, without a window the user can see.
        private readonly bool _renew;
        private readonly Timer _renewalTimer = new() { Interval = 1000 };
        private int _renewalSeconds;
        private bool _askedAccounts;

        // Metrolist reads this exit code to point the user to Token login.
        private const int WebView2UnavailableExitCode = 3;

        // The kept browser is signed out too, so only the user can sign in again.
        private const int SignedOutExitCode = 4;

        // A page replaces the cookies shortly after it opens. A copy taken earlier would soon be refused.
        private const int SettleMilliseconds = 4000;

        public LoginForm(string? outputPath, string provider, string? loginUrl, string? profile, bool renew)
        {
            _profile = profile;
            _renew = renew;
            _outputPath = outputPath;
            _provider = provider;
            _loginUrl = loginUrl;
            Text = provider == "spotify" ? "VibeBox: вход в Spotify" : "VibeBox: вход в YouTube Music";
            Size = new System.Drawing.Size(800, 800);
            StartPosition = FormStartPosition.CenterScreen;
            Icon = System.Drawing.Icon.ExtractAssociatedIcon(Application.ExecutablePath);

            _webView = new WebView2 { Dock = DockStyle.Fill };
            Controls.Add(_webView);
            if (renew) HideFromUser();
        }

        protected override bool ShowWithoutActivation => _renew;

        protected override CreateParams CreateParams
        {
            get
            {
                const int toolWindow = 0x80, noActivate = 0x08000000;
                var parameters = base.CreateParams;
                if (_renew) parameters.ExStyle |= toolWindow | noActivate;
                return parameters;
            }
        }

        private void HideFromUser()
        {
            FormBorderStyle = FormBorderStyle.None;
            ShowInTaskbar = false;
            StartPosition = FormStartPosition.Manual;
            Location = new System.Drawing.Point(-32000, -32000);
        }

        // A failure closes the window. In the constructor that ended in a crash instead of the exit code.
        protected override void OnShown(EventArgs e)
        {
            base.OnShown(e);
            InitializeAsync();
        }

        private async void InitializeAsync()
        {
            try
            {
                _userDataFolder = _profile ?? Path.Combine(Path.GetTempPath(), "VibeBox-login-" + Guid.NewGuid().ToString("N"));

                try
                {
                    var env = await CoreWebView2Environment.CreateAsync(null, _userDataFolder);
                    var controllerOptions = env.CreateCoreWebView2ControllerOptions();
                    controllerOptions.IsInPrivateModeEnabled = _profile == null;
                    await _webView.EnsureCoreWebView2Async(env, controllerOptions);
                }
                catch (Exception ex)
                {
                    Console.Error.WriteLine("WebView2 is unavailable: " + ex.Message);
                    Environment.ExitCode = WebView2UnavailableExitCode;
                    Close();
                    return;
                }

                _webView.CoreWebView2.IsMuted = _renew;
                if (_renew)
                {
                    _webView.CoreWebView2.NewWindowRequested += (_, request) => request.Handled = true;
                    _renewalTimer.Tick += (_, _) => WatchRenewal();
                    _renewalTimer.Start();
                }
                _webView.CoreWebView2.SourceChanged += OnSourceChanged;
                _extractionTimer.Tick += async (_, _) => await ExtractForCurrentSourceAsync();
                _extractionTimer.Start();
                string loginUrl = _provider == "spotify"
                    ? "https://accounts.spotify.com/login?continue=https%3A%2F%2Fopen.spotify.com%2F"
                    : _renew ? "https://music.youtube.com/"
                    : _loginUrl ?? "https://accounts.google.com/ServiceLogin?continue=https://music.youtube.com";
                _webView.CoreWebView2.Navigate(loginUrl);
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine("Login initialization failed: " + ex.Message);
                Close();
            }
        }

        protected override void OnFormClosed(FormClosedEventArgs e)
        {
            _extractionTimer.Dispose();
            _renewalTimer.Dispose();
            if (_profile == null)
            {
                _webView.Dispose();
                if (_userDataFolder != null) TryDeleteDirectory(_userDataFolder);
            }
            else
            {
                CloseKeptBrowser();
                // An unfinished sign-in leaves nothing worth keeping.
                if (!_completion.IsCompleted && !_renew) TryDeleteDirectory(_profile);
                else RemoveCaches(_profile);
            }
            base.OnFormClosed(e);
        }

        // The browser writes the cookies to the disk while it closes.
        private void CloseKeptBrowser()
        {
            Process? browser = null;
            try
            {
                if (_webView.CoreWebView2 != null) browser = Process.GetProcessById((int)_webView.CoreWebView2.BrowserProcessId);
            }
            catch (Exception)
            {
                // It has already closed.
            }
            _webView.Dispose();
            if (browser == null) return;
            using (browser)
            {
                for (var wait = 0; wait < 100 && !browser.WaitForExit(50); wait++) Application.DoEvents();
            }
        }

        // Pages and pictures are not needed for the next renewal, only the sign-in is.
        private static void RemoveCaches(string profile)
        {
            var browser = Path.Combine(profile, "EBWebView");
            if (!Directory.Exists(browser)) return;
            foreach (var name in new[] { "Cache", "Code Cache", "GPUCache", "DawnGraphiteCache", "DawnWebGPUCache", "Service Worker" })
                TryDeleteDirectory(Path.Combine(browser, "Default", name));
            foreach (var name in new[] { "GrShaderCache", "ShaderCache", "GraphiteDawnCache", "component_crx_cache", "Crashpad", "BrowserMetrics" })
                TryDeleteDirectory(Path.Combine(browser, name));
        }

        private void WatchRenewal()
        {
            if (_completion.IsCompleted || _extracting) return;
            _renewalSeconds++;
            // YouTube forgot the sign-in: the Google account may still be signed in and opens YouTube again by itself.
            if (_renewalSeconds >= 12 && !_askedAccounts)
            {
                _askedAccounts = true;
                _webView.CoreWebView2.Navigate("https://accounts.google.com/ServiceLogin?passive=true&continue=https%3A%2F%2Fmusic.youtube.com%2F");
            }
            else if (_renewalSeconds >= 35)
            {
                Environment.ExitCode = SignedOutExitCode;
                Close();
            }
        }

        private static void TryDeleteDirectory(string path)
        {
            for (int attempt = 0; attempt < 5 && Directory.Exists(path); attempt++)
            {
                try
                {
                    Directory.Delete(path, true);
                }
                catch
                {
                    System.Threading.Thread.Sleep(200);
                }
            }
        }

        private async void OnSourceChanged(object? sender, CoreWebView2SourceChangedEventArgs e)
        {
            await ExtractForCurrentSourceAsync();
        }

        private async Task ExtractForCurrentSourceAsync()
        {
            if (_completion.IsCompleted || _extracting || IsDisposed) return;
            _extracting = true;
            try
            {
                var uri = new Uri(_webView.CoreWebView2.Source);
                if (uri.Scheme != "https") return;
                if (_provider == "spotify" && uri.Host == "open.spotify.com") await TryExtractSpotifyAsync();
                else if (_provider != "spotify" && uri.Host == "music.youtube.com") await TryExtractAsync();
            }
            finally
            {
                _extracting = false;
            }
        }

        private async Task TryExtractSpotifyAsync()
        {
            try
            {
                var cookies = await _webView.CoreWebView2.CookieManager.GetCookiesAsync("https://open.spotify.com");
                var sessionCookie = cookies.FirstOrDefault(cookie => cookie.Name == "sp_dc")?.Value;
                if (string.IsNullOrWhiteSpace(sessionCookie)) return;

                var result = new { spotifyCookie = sessionCookie };
                if (WriteResult(result))
                {
                    _webView.CoreWebView2.CookieManager.DeleteAllCookies();
                    Close();
                }
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine("Spotify extraction failed: " + ex.Message);
            }
        }

        private async Task TryExtractAsync()
        {
            try
            {
                if (_profile != null)
                {
                    if (await ReadYouTubeAsync() == null) return;
                    if (!_renew) Hide();
                    await Task.Delay(SettleMilliseconds);
                }
                var result = await ReadYouTubeAsync();
                if (result != null && WriteResult(result))
                {
                    if (_profile == null) _webView.CoreWebView2.CookieManager.DeleteAllCookies();
                    Close();
                }
                else if (_profile != null && !_renew) Show();
            }
            catch (Exception ex)
            {
                Console.Error.WriteLine("Extraction failed: " + ex.Message);
            }
        }

        private async Task<YouTubeCredentials?> ReadYouTubeAsync()
        {
            var cookieManager = _webView.CoreWebView2.CookieManager;

            var musicCookies = await cookieManager.GetCookiesAsync("https://music.youtube.com");
            var youtubeCookies = await cookieManager.GetCookiesAsync("https://www.youtube.com");

            var allCookies = new Dictionary<string, string>();
            foreach (var c in youtubeCookies) allCookies[c.Name] = c.Value;
            foreach (var c in musicCookies) allCookies[c.Name] = c.Value;

            // Read one page snapshot; cookies can arrive before ytcfg is populated.
            string snapshot = await _webView.CoreWebView2.ExecuteScriptAsync(@"(() => {
                const yt = window.yt?.config_;
                const cfg = window.ytcfg?.data_;
                const index = yt?.SESSION_INDEX ?? cfg?.SESSION_INDEX;
                return {
                    visitorData: yt?.VISITOR_DATA || cfg?.VISITOR_DATA,
                    dataSyncId: yt?.DATASYNC_ID || cfg?.DATASYNC_ID,
                    authUser: index == null ? null : String(index),
                    loggedIn: yt?.LOGGED_IN ?? cfg?.LOGGED_IN ?? null
                };
            })()");
            return LoginCompletion.ReadYouTubeCredentials(allCookies, snapshot, _renew);
        }

        private bool WriteResult<T>(T result) => _completion.TryWrite(result, payload =>
        {
            string json = new JavaScriptSerializer().Serialize(payload);
            if (_outputPath == null)
            {
                // Console.Out would use the system code page here, the program reads UTF-8.
                var bytes = new UTF8Encoding(false).GetBytes(json);
                using var output = Console.OpenStandardOutput();
                output.Write(bytes, 0, bytes.Length);
                output.Flush();
            }
            else
            {
                File.WriteAllText(_outputPath, json);
            }
        });
    }
}
