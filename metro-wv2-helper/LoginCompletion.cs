using System;
using System.Collections.Generic;
using System.Globalization;
using System.Linq;
using System.Threading;
using System.Web.Script.Serialization;

namespace System.Runtime.CompilerServices
{
    // Records need this type, and .NET Framework does not have it.
    internal static class IsExternalInit { }
}

namespace MetroWv2Helper
{
    internal record YouTubeCredentials(string cookie, string visitorData, string dataSyncId, string authUser);

    internal sealed class LoginCompletion
    {
        private int _claimed;
        public bool IsCompleted => Volatile.Read(ref _claimed) != 0;

        public bool TryWrite<T>(T payload, Action<T> write)
        {
            if (Interlocked.CompareExchange(ref _claimed, 1, 0) != 0) return false;
            try
            {
                write(payload);
                return true;
            }
            catch
            {
                Volatile.Write(ref _claimed, 0);
                throw;
            }
        }

        public static YouTubeCredentials? ReadYouTubeCredentials(IReadOnlyDictionary<string, string> cookies, string snapshot, bool requireSignedIn = false)
        {
            if (!new[] { "SAPISID", "__Secure-3PAPISID", "__Secure-1PAPISID" }
                .Any(name => cookies.TryGetValue(name, out var value) && !string.IsNullOrWhiteSpace(value))) return null;
            try
            {
                if (new JavaScriptSerializer().DeserializeObject(snapshot) is not Dictionary<string, object> root) return null;
                string? Read(string name) => root.TryGetValue(name, out var value) ? value as string : null;
                // Old cookies are still there when YouTube no longer accepts them, so a renewal needs the word of the page.
                if (requireSignedIn && !(root.TryGetValue("loggedIn", out var loggedIn) && loggedIn is true)) return null;
                var visitor = Read("visitorData");
                var dataSyncId = Read("dataSyncId")?.Split(new[] { "||" }, StringSplitOptions.RemoveEmptyEntries).FirstOrDefault() ?? string.Empty;
                var authUser = Read("authUser");
                if (string.IsNullOrWhiteSpace(visitor) ||
                    !int.TryParse(authUser, NumberStyles.None, CultureInfo.InvariantCulture, out var index) || index < 0) return null;
                return new YouTubeCredentials(string.Join("; ", cookies.Select(kv => $"{kv.Key}={kv.Value}")), visitor!, dataSyncId, authUser!);
            }
            catch (Exception error) when (error is ArgumentException or InvalidOperationException)
            {
                return null;
            }
        }
    }
}
