using System;
using Depano.Conduite;

namespace Depano.Interface;

internal static class Programme
{
    /// <summary>« agent » est le rôle du programme relancé en administrateur ; sinon, la fenêtre s'ouvre.</summary>
    [STAThread]
    private static int Main(string[] arguments)
    {
        if (arguments is ["agent", var canal, var parent] && int.TryParse(parent, out var processus))
            return Agent.Executer(canal, processus).GetAwaiter().GetResult();
        var application = new App();
        application.InitializeComponent();
        return application.Run();
    }
}
