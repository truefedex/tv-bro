# TV Bro trademark policy

The source code of TV Bro is free software under the BSD 3-Clause License (see
[LICENSE.md](LICENSE.md)). That license covers the code only. It gives no rights to
the name and the look of the app, which identify the project of Fedir Tsapana:

- the name "TV Bro", alone or as part of another name;
- the app icon, the logo and the TV banner (`app/src/main/res/mipmap-*`,
  `metadata/en-US/images/icon.png`, `tvBanner.png`, `featureGraphic.png` and other
  pictures of the app's branding);
- the application ids `com.phlox.tvwebbrowser` and those that start with it
  (`com.phlox.tvwebbrowser.foss`, `com.phlox.tvwebbrowser.gecko`, ...).

This policy says how they may be used. Its aim is that users always know whether
what they install is the app of this project or something made from it.

## What you may do without asking

- **Redistribute unmodified builds.** You may distribute the app under its name and
  icon when it is built from the unmodified source of a release of this repository
  (a tag of the form `vX.Y.Z`), with only the changes a build needs that do not
  change what the app does: signing, removing parts the chosen build flavor does not
  use, or building it with free tools in place of prebuilt ones. App stores and
  repositories that build the app from source, such as F-Droid, may do so.
  Redistributing the APKs of the
  [GitHub releases](https://github.com/truefedex/tv-bro/releases) as they are is
  allowed too.
- **Talk about the project.** You may use the name to refer to TV Bro truthfully:
  in reviews, articles, tutorials, lists of apps, and to say that your app is
  "based on TV Bro" or "a fork of TV Bro".

## What a modified version must do

If you distribute an app built from changed source (a fork), it must:

1. have a name that does not contain "TV Bro" and is not confusingly similar to it;
2. have its own icon, logo and banner, not those of TV Bro or ones easily mistaken
   for them;
3. have an application id that does not start with `com.phlox.tvwebbrowser`;
4. not suggest that it is made, endorsed or supported by this project or its
   author, and not send its users to this project for support.

Saying in its description or its About screen that it is based on TV Bro, with a
link to https://github.com/truefedex/tv-bro, is welcome.

## Anything else

For any other use of the name or the icon (merchandise, a domain name, a bundled
build for devices, ...), ask first: open an issue at
https://github.com/truefedex/tv-bro/issues.
