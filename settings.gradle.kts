pluginManagement { repositories { google(); mavenCentral(); gradlePluginPortal() } }
dependencyResolutionManagement { repositories { google(); mavenCentral() } }
rootProject.name = "biblioteca-app"
include(":core")
// Con -PsoloCore si provano le regole sui dati senza Android SDK.
if (!providers.gradleProperty("soloCore").isPresent) include(":app")
