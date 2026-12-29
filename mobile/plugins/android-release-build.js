const fs = require('fs');
const path = require('path');
const { withDangerousMod, withGradleProperties, withProjectBuildGradle } = require('expo/config-plugins');

const MARK = 'android-release-build';

// What a release build (APK) needs, and Expo Go does not.
//
// Stripe can add a bank card to Google Wallet. For that it names a library that Google gives only to approved partners, so a build stops with
// "Could not find play-services-tapandpay". This app does not add cards to Google Wallet, so the library is left out, and the step that
// removes unused code (R8) is told that those classes are missing on purpose.
function withoutTapAndPay(config) {
  config = withProjectBuildGradle(config, (project) => {
    if (!project.modResults.contents.includes(MARK)) {
      project.modResults.contents += `
// ${MARK}
allprojects {
  configurations.configureEach {
    exclude group: 'com.google.android.gms', module: 'play-services-tapandpay'
  }
}
`;
    }
    return project;
  });
  return withDangerousMod(config, ['android', (project) => {
    const file = path.join(project.modRequest.platformProjectRoot, 'app', 'proguard-rules.pro');
    const rules = fs.readFileSync(file, 'utf8');
    if (!rules.includes(MARK)) fs.writeFileSync(file, `${rules}\n# ${MARK}\n-dontwarn com.stripe.android.pushProvisioning.**\n`);
    return project;
  }]);
}

// With 512 MB the build tool runs out of memory for its own classes.
const withMoreMemory = (config) =>
  withGradleProperties(config, (project) => {
    const setting = project.modResults.find((item) => item.type === 'property' && item.key === 'org.gradle.jvmargs');
    if (setting) setting.value = setting.value.replace(/MaxMetaspaceSize=\S+/, 'MaxMetaspaceSize=1024m');
    return project;
  });

module.exports = (config) => withMoreMemory(withoutTapAndPay(config));
