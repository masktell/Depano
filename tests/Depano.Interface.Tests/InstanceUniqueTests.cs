namespace Depano.Interface.Tests;

public class InstanceUniqueTests
{
    [Fact]
    public void Second_lancement()
    {
        var nom = $"DepanoTest{Guid.NewGuid():N}";
        using var rappele = new ManualResetEventSlim();
        using (var premiere = InstanceUnique.Ouvrir(nom, rappele.Set))
        {
            Assert.NotNull(premiere);
            Assert.False(rappele.IsSet);
            Assert.Null(InstanceUnique.Ouvrir(nom, () => { }));
            Assert.True(rappele.Wait(TimeSpan.FromSeconds(5)));
        }
        using var suivante = InstanceUnique.Ouvrir(nom, () => { });
        Assert.NotNull(suivante);
    }
}
