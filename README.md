# PingCode Plugin

## About PingCode Plugin

PingCode Plugin is an open source Jenkins plugin with two complementary capabilities:

1. **Build and deploy records** — sync Jenkins builds and deployments into PingCode, and associate them with work items via `#ID`.
2. **Job event webhooks** — post Notification-compatible job lifecycle events (and optional custom statuses) to PingCode Flow webhook URLs so Flow can react to Jenkins job stages.

Use either or both; they are independent.

## Usage with PingCode

### Using PingCode `ID`

Using `#ID`in your commit messages, branch names and pull request titles, then the Jenkins plugin will automatically connect related builds and deployments when the job is running. As a result, team members will find the builds/deployments with related work items. `ID` is a unique identifier of a work item which can be found in PingCode at the top-left corner in its popup window.

| Category                              | Syntax                                                  | Example                                    |
| ------------------------------------- | ------------------------------------------------------- | ------------------------------------------ |
| Branch name                           | Supports bind to multiple `#ID` split "/".      | terry/#PLM-100/#PLM-101                    |
| Commit message and pull request title | Supports bind to multiple `#ID` split by space. | fix(doc): #PLM-100 #PLM-101 update the doc |

## Install

### Jenkins Marketplace

1. Login to your Jenkins server.
2. Navigate to the Plugin Manager.
3. Select the "Available" tab and search for `PingCode` as the plugin name then install it.
4. Restart jenkins for the install to take effect.

### Manual Install

1. Download pingcode.hpi from [pingcode jenkins plugins archive url](http://cdn.pingcode.com/jenkins/latest/pingcode.hpi).
2. Login to your Jenkins server.
3. Navigate to the Plugin Manager.
4. Select the "Advanced" tab and navigate to the Upload Plugin, upload pingcode.hpi file.
5. Restart jenkins for the install to take effect.

## Configure

### Create PingCode REST API App

1. Login to PingCode.
2. Go to "Admin console > Apps > Credentials" page.
3. Click "New".
4. Enter the following information:
   - App name.
   - Authentication method - `Client Credentials`.
   - Permission - The range of data that can be accessed. Give `DevOps data integration: Build` and `DevOps data integration: Delivery` read and write permission.
5. Copy Client ID and Client Secret.

### Configure Plugin

1. On the left navigation bar > `Manage Jenkins` > `Configure System` > `PingCode application`.
2. Enter the following information:
    - `Endpoint` - The URL of PingCode REST API. The default value is `https://open.pingcode.com`.
    - `Client id` - Copy from PingCode `Custom application` page (Client ID column).
    - `Client secret` - Click Add > Jenkins
      - For Kind, select `Secret text`.
      - For Secret, copy from PingCode `Custom application` page (Secret column).

      Once you add it successfully, you will find this Secret in the `Client secret` list and select it as a `Client secret`.

3. Click `Test Connection` to make sure your credentials are valid.

> **Note:** Job event webhooks (Flow) do **not** use these REST API credentials. They only need the Flow webhook URL configured on each Job (see [Job event webhooks](#job-event-webhooks-pingcode-flow)).

## Usage

The plugin supports `Freestyle project` and Pipeline (Declarative or Scripted).
Usage below is split into the two capabilities from [About](#about-pingcode-plugin).

### Build and deploy records

Sync build/deploy data into PingCode (requires [Configure](#configure)). Work items are linked via `#ID` (see [Usage with PingCode](#usage-with-pingcode)) or `specifiedWorkItems`.

#### Freestyle project

  1. Go into a specific Freestyle project in Jenkins.
  2. Find "Add post-build action" and click it.

  ![post.png](https://ftp.bmp.ovh/imgs/2020/08/5d033ad82a35cf5b.png)

##### Send build information

   1. Select `PingCode: create build record`.
   2. Enter the following information:

       - `Overview pattern` - Optional. A regular expression is used to match the result summary in the build output for display in PingCode.
         ![YqA1XQ.png](https://ftp.bmp.ovh/imgs/2020/08/3e86113c07f92196.png)

       - `Default summary` - Optional. If no information can be matched from the result logs, this value will be sent by default.

         ![default summary](https://ftp.bmp.ovh/imgs/2020/08/74a0b2938e370041.png)

      - `Result url` - Optional. A url of result for display in pingcode. if empty, the jenkins console result url will be used.
         ![result url](https://ftp.bmp.ovh/imgs/2020/08/ab6d2a256c19640f.png)

      - `Specified identifiers` - Optional. list of work item identifiers. for example `PLM-100,PLM-101`. If it is empty then the command will get the work item identifiers in the SCM.
               ![specified identifiers](https://s1.ax1x.com/2022/05/17/O4XHij.png)

  Finally, save these configurations. When the build is triggered, it will post the build information to PingCode. If there is a PingCode `#ID` in branch name, commit message or pull request title, you will get views in PingCode agile project about what happening on build.

##### Send deployment information

   1. Select `PingCode: create deploy record`.
   2. Enter the following information:

       - `Release name` - Required. The name of the release. You can use environment variables for dynamic variable substitution in the name. For example: `release-${BUILD_ID}`, which means that the release name is dynamically generated using the `BUILD_ID`. All environment variables injected by the plugin can be used. If the environment variable does not exist, the source character will be retained.
       - `Environment name` - Required. The name of environment that the code will be deployed to. If the environment does not exist, the plugin will automatically create.
       - `Release URL` - Optional. A URL that can view the detail deployment results. If it is empty, no related links are displayed in PingCode.
       - `Specified identifiers` - Optional. list of work item identifiers. for example `PLM-100,PLM-101`. If it is empty then the command will get the work item identifiers in the SCM.

       ![YbTMt0.png](https://s1.ax1x.com/2022/05/17/O4jKFH.png)

  Finally, save these configurations. When the deployment is triggered, it will post the deployment information to PingCode. If there is a PingCode `#ID` in branch name, commit message or pull request title, you will get views in PingCode agile project about what happening on deployment.

#### Pipeline project

##### Send build information

When the pipeline is triggered, it will post the build information to PingCode. If there is a PingCode `#ID` in branch name, commit message or pull request title, you will get views in PingCode agile project about what happening on build.

###### Declarative Pipeline

```syntaxhighlighter-pre
pipeline {
    agent any
    stages {
        stage('Build') {
            steps {
                checkout scm
                sh 'echo build'
            }
        }
    }
    post {
        always {
            pingcodeBuildRecord(
                overviewPattern: '^JENKINS',
                defaultSummary: 'Great, build successfully.',
                resultURL: "https://your-host/result-${env.BUILD_ID}",
                specifiedWorkItems: 'PLM-100,PLM-101',
                failOnError: false
            )
        }
    }
}
```

###### Scripted Pipeline

```syntaxhighlighter-pre
node {
    def summaryMessage = "Summary message"

    try {
        def scmVars = checkout scm
        sh "printenv"
        summaryMessage = "Great, build successfully."
    }
    catch(e) {
        echo e.getMessage()
        summaryMessage = e.getMessage()
    }
    finally{
        pingcodeBuildRecord(
            overviewPattern: "^JENKINS",
            defaultSummary: "${summaryMessage}",
            resultURL: "https://your-host/result-${env.BUILD_ID}",
            specifiedWorkItems: "PLM-100,PLM-101",
            failOnError: false
        )
    }
}
```

About `pingcodeBuildRecord`, you can get the following information:

- `overviewPattern` - Optional. A regular expression is used to match the result summary in the build result for display in PingCode.
- `defaultSummary` - Optional. If no information can be matched from the result logs, this value will be sent by default.
- `resultURL` - Optional. A URL that can view the detail results. If it is empty, no related links are displayed in PingCode.
- `workItemIdentifiers` - Optional. list of work item identifiers. If it is empty then the command will get the work item identifiers in the SCM.
- `failOnError` - Optional. When the value is true, if the process of sending build data to PingCode fails, the entire build will be marked as failed in Jenkins, otherwise Jenkins' build results will not be affected by it. The default value is false.

##### Send deployment information

When the pipeline is triggered, it will post the deployment information to PingCode. If there is a PingCode `#ID` in branch name, commit message or pull request title, you will get views in PingCode agile project about what happening on deployment.

###### Declarative Pipeline

```syntaxhighlighter-pre
pipeline {
    agent any
    stages {
        stage('Deploy') {
            steps {
                checkout scm
                sh 'echo deploy'
            }
        }
    }
    post {
        always {
            pingcodeDeployRecord(
                releaseName: "release-${env.BUILD_ID}",
                environmentName: 'Product',
                releaseURL: "https://www.pingcode.com/release-${env.BUILD_ID}",
                specifiedWorkItems: 'PLM-100,PLM-101',
                failOnError: false
            )
        }
    }
}
```

###### Scripted Pipeline

```syntaxhighlighter-pre
node {
    try {
        def scmVars = checkout scm
        sh "printenv"
    }
    catch(e) {
        echo e.getMessage()
    }
    finally{
        pingcodeDeployRecord(
           releaseName: "release-${BUILD_ID}",
           environmentName: "Product",
           releaseURL: "https://www.pingcode.com/release-${JENKINS_HOME}",
           specifiedWorkItems: "PLM-100,PLM-101",
           failOnError: false
       )
    }
}
```

Ref `pingcodeDeployRecord`, you can get the following information:

- `releaseName`- Required. The name of the release. You can use environment variables for dynamic variable substitution in the name. For example: `release-${BUILD_ID}`, which means that the release name is dynamically generated using the `BUILD_ID`. All environment variables injected by the plugin can be used. If the environment variable does not exist, the source character will be retained.
- `environmentName` - Required. The name of environment that the code will be deployed to. If the environment does not exist, the plugin will automatically create.
- `releaseURL` - Optional. A URL that can view the detail deployment results. If it is empty, no related links are displayed in PingCode.
- `workItemIdentifiers` - Optional. list of work item identifiers. If it is empty then the command will get the work item identifiers in the SCM.
- `failOnError` - Optional. When the value is true, if the process of sending deployment data to PingCode fails, the entire deployment will be marked as failed in Jenkins, otherwise Jenkins' deployment results will not be affected by it. The default value is false.

### Job event webhooks (PingCode Flow)

Post Notification-compatible JSON to PingCode Flow webhook URLs.
This is independent of build/deploy record sync and does **not** require the REST API app credentials.

Configure webhook endpoints on the Job once (Freestyle or Pipeline). After that, lifecycle events are posted automatically. Optionally post a **custom** `build.status` from Freestyle post-build actions or Pipeline steps.

#### Get the webhook URL from Flow

1. In PingCode Flow, open the Jenkins Job related trigger element in your rule (for example **变更Jenkins Job状态**).
2. Find the **Webhook URL** field and copy it.

#### Configure endpoints on the Job

1. Open the Job → **Configure**.
2. Find **PingCode: Job event webhooks**.
3. Click **Add Endpoint** and paste the webhook URL copied from Flow.
4. Enter the following information:

   - `Event` - Optional. Job lifecycle event triggering notification. Default `All Events` (or `QUEUED` / `STARTED` / `COMPLETED` / `FINALIZED`).
   - `URL` - Required. Where to send messages (the Flow webhook URL).
   - `Timeout` - Optional. Timeout in ms. Default `30000`.
   - `Retries` - Optional. Extra attempts after failure. Default `0`.
   - `Branch` - Optional. Notify on matching branches only (regex). Default `.*`.

   ![PingCode Job event webhooks endpoints](docs/images/job-event-webhooks-endpoints.jpg)

5. Save.

When endpoints are configured, the plugin posts on `QUEUED`, `STARTED`, `COMPLETED`, and `FINALIZED`.
`build.status` is the Jenkins result (`SUCCESS`, `FAILURE`, …). Failed posts are logged and do **not** fail the run.
Flow filters by phase/status on its side.

#### Freestyle project

Automatic lifecycle events only need the Job endpoints above.

To post a **custom** `build.status` at the end of the build:

  1. Go into a specific Freestyle project in Jenkins.
  2. Find "Add post-build action" and click it.

  ![post.png](https://ftp.bmp.ovh/imgs/2020/08/5d033ad82a35cf5b.png)

##### Post custom job event status

   1. Select `PingCode: post custom job event status`.
   2. Enter the following information:

       - `Status` - Required. Any non-empty string written to `build.status`.
       - `Phase` - Optional. One of `NONE` (default), `QUEUED`, `STARTED`, `COMPLETED`, `FINALIZED`.
       - `Notes` - Optional. Written to `build.notes`.
       - `Fail on error` - Optional. When true, fail the build if posting fails.

  Finally, save these configurations. The action runs after build steps finish (end-of-job business labels, not mid-build states).
  Custom notifies skip the endpoint `Event` filter but still respect `Branch`.
  If both automatic `SUCCESS` and a custom status are posted, isolate them with Flow filters or separate webhook URLs.

#### Pipeline project

Automatic lifecycle events only need the Job endpoints above.

##### Post custom job event status

Call `pingcodeJobEvent` anywhere in the job (including mid-pipeline, e.g. before approval) to post a custom `build.status` to the same Job webhook URLs.

###### Declarative Pipeline

```syntaxhighlighter-pre
pipeline {
    agent any
    stages {
        stage('Build') {
            steps {
                checkout scm
                sh 'echo build'
                pingcodeJobEvent(
                    status: 'waiting_approval',
                    phase: 'NONE',
                    notes: 'need review',
                    failOnError: false
                )
            }
        }
    }
}
```

###### Scripted Pipeline

```syntaxhighlighter-pre
node {
    checkout scm
    sh 'echo build'
    pingcodeJobEvent(
        status: 'waiting_approval',
        phase: 'NONE',
        notes: 'need review',
        failOnError: false
    )
}
```

About `pingcodeJobEvent`, you can get the following information:

- `status` - Required. Any non-empty string written to `build.status`.
- `phase` - Optional. One of `NONE` (default), `QUEUED`, `STARTED`, `COMPLETED`, `FINALIZED`.
- `notes` - Optional. Written to `build.notes`.
- `failOnError` - Optional. When true, fail the step if posting fails. The default value is false.

Custom notifies skip the endpoint `Event` filter but still respect `Branch`.
If both automatic `SUCCESS` and a custom status are posted, isolate them with Flow filters or separate webhook URLs.

## View Builds/Deployments in PingCode

Get views in PingCode agile project about what’s happening and insights with your Jenkins for things like:

- Build
- Deployment

![Y79yrV.png](https://s1.ax1x.com/2020/05/20/Y79yrV.png)

If you have any questions, please visit [https://pingcode.com/](https://pingcode.com/) and they will route it to the correct team to help you.
