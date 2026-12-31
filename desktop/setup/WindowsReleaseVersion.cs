using System;
using System.IO;
using System.Text;
using System.Text.RegularExpressions;

internal static class WindowsReleaseVersion
{
    private static readonly Lazy<string> Release = new Lazy<string>(Read);
    internal static string Value { get { return Release.Value; } }
    private static string Read()
    {
        using (var stream = typeof(WindowsReleaseVersion).Assembly.GetManifestResourceStream("desktop-version.txt"))
        {
            if (stream == null) throw new InvalidDataException("Missing desktop release metadata.");
            using (var reader = new StreamReader(stream, Encoding.UTF8, true))
            {
                string value = reader.ReadToEnd().Trim();
                if (!Regex.IsMatch(value, @"\A[0-9]+\.[0-9]+\.[0-9]+\z"))
                    throw new InvalidDataException("Invalid desktop release metadata.");
                return value;
            }
        }
    }
}
