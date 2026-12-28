package io.jenkins.plugins.worktile.stage;

import hudson.model.Item;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import jenkins.branch.Branch;
import jenkins.scm.api.SCMFileSystem;
import jenkins.scm.api.SCMHead;
import jenkins.scm.api.SCMRevision;
import jenkins.scm.api.SCMSource;
import hudson.model.TaskListener;
import org.jenkinsci.plugins.workflow.multibranch.BranchJobProperty;
import org.jenkinsci.plugins.workflow.multibranch.WorkflowBranchProjectFactory;
import org.jenkinsci.plugins.workflow.multibranch.WorkflowMultiBranchProject;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTPipelineDef;
import org.jenkinsci.plugins.pipeline.modeldefinition.ast.ModelASTStage;
import org.jenkinsci.plugins.pipeline.modeldefinition.parser.Converter;
import org.jenkinsci.plugins.workflow.cps.CpsFlowDefinition;
import org.jenkinsci.plugins.workflow.cps.CpsScmFlowDefinition;
import org.jenkinsci.plugins.workflow.flow.FlowDefinition;
import org.jenkinsci.plugins.workflow.job.WorkflowJob;

/** Reads only the configured Jenkinsfile. No build or Pipeline script is run. */
public final class StageDefinitions {
    private StageDefinitions() {}

    public static List<String> names(WorkflowJob job) throws IOException, InterruptedException {
        job.checkPermission(Item.READ);
        job.checkPermission(Item.EXTENDED_READ);
        FlowDefinition definition = job.getDefinition();
        String script;
        if (definition instanceof CpsFlowDefinition) {
            script = ((CpsFlowDefinition) definition).getScript();
        } else if (definition instanceof CpsScmFlowDefinition) {
            CpsScmFlowDefinition scmDefinition = (CpsScmFlowDefinition) definition;
            try (SCMFileSystem fs = SCMFileSystem.of(job, scmDefinition.getScm())) {
                if (fs == null) {
                    throw new IOException("SCM definition is not readable");
                }
                script = fs.child(scmDefinition.getScriptPath()).contentAsString();
            }
        } else if ("org.jenkinsci.plugins.workflow.multibranch.SCMBinder".equals(definition.getClass().getName())) {
            BranchJobProperty property = job.getProperty(BranchJobProperty.class);
            if (property == null || !(job.getParent() instanceof WorkflowMultiBranchProject)) {
                throw new UnsupportedDefinitionException("Unsupported multibranch Job");
            }
            WorkflowMultiBranchProject project = (WorkflowMultiBranchProject) job.getParent();
            if (!(project.getProjectFactory() instanceof WorkflowBranchProjectFactory)) {
                throw new UnsupportedDefinitionException("Unsupported multibranch factory");
            }
            Branch branch = property.getBranch();
            SCMSource source = project.getSCMSource(branch.getSourceId());
            if (source == null) throw new IOException("SCM source not found");
            SCMHead head = branch.getHead();
            SCMRevision tip = source.fetch(head, TaskListener.NULL);
            if (tip == null) throw new IOException("SCM revision unavailable");
            SCMRevision trusted = source.getTrustedRevision(tip, TaskListener.NULL);
            if (trusted == null) throw new IOException("Trusted SCM revision unavailable");
            String path = ((WorkflowBranchProjectFactory) project.getProjectFactory()).getScriptPath();
            try (SCMFileSystem fs = SCMFileSystem.of(source, head, trusted)) {
                if (fs == null) throw new IOException("SCM definition is not readable");
                script = fs.child(path).contentAsString();
            }
        } else {
            throw new UnsupportedDefinitionException("Unsupported Pipeline definition");
        }
        return parse(script);
    }

    static List<String> parse(String script) {
        ModelASTPipelineDef model;
        try {
            model = Converter.scriptToPipelineDef(script);
        } catch (RuntimeException ex) {
            throw new UnsupportedDefinitionException("Unreadable Declarative Pipeline", ex);
        }
        if (model == null || model.getStages() == null) {
            throw new UnsupportedDefinitionException("Missing Declarative Pipeline stages");
        }
        List<String> names = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        if (model.getStages().getStages() == null) return names;
        for (ModelASTStage stage : model.getStages().getStages()) {
            String name = stage.getName();
            if (name == null || name.isEmpty() || !seen.add(name)) {
                throw new UnsupportedDefinitionException("Duplicate or invalid stage name");
            }
            names.add(name);
        }
        return names;
    }

    public static final class UnsupportedDefinitionException extends IllegalArgumentException {
        public UnsupportedDefinitionException(String message) { super(message); }
        public UnsupportedDefinitionException(String message, Throwable cause) { super(message, cause); }
    }
}
