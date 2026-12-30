// SPDX-License-Identifier: Apache-2.0
// Copyright 2026 Fred Hauschel

package io.kogn.resourceengine.starter;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.springframework.beans.factory.BeanFactoryUtils;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;

import io.kogn.rdf.dataset.GraphExport;
import io.kogn.rdf.dataset.GraphImport;
import io.kogn.rdf.shacl.ShaclValidation;

import io.kogn.resourceengine.persistence.StorageBackend;
import io.kogn.resourceengine.persistence.TurtlePrefixes;

/**
 * Stops the start of an application that has no storage backend, or more than one, with a message
 * that says what to do (ADR-75: every application includes its backend itself, and nothing at build
 * time notices a missing or a second one).
 *
 * <p>Each of the five ports a backend implements needs exactly one bean, whether it comes from a
 * backend module or from the application itself. That holds for {@link StorageBackend} too when the
 * application opens its store on its own: a backend is all five.</p>
 *
 * <p><strong>Why a check of its own.</strong> For a missing bean Spring names a type, not the module to
 * add. For two it is silent in the worst case: it injects the bean that happens to be named like the
 * parameter, or the one marked primary, and an application would write its data with a backend nobody
 * chose. The check looks at the bean definitions before any bean is created, so it comes before the
 * store is opened, also when the application opens it.</p>
 */
final class ExactlyOneStorageBackend implements BeanFactoryPostProcessor {

    private static final List<Class<?>> PORTS =
            List.of(StorageBackend.class, ShaclValidation.class, GraphImport.class, GraphExport.class,
                    TurtlePrefixes.class);

    @Override
    public void postProcessBeanFactory(final ConfigurableListableBeanFactory beanFactory) {
        List<String> missing = new ArrayList<>();
        List<String> ambiguous = new ArrayList<>();
        for (Class<?> port : PORTS) {
            String[] beans = BeanFactoryUtils.beanNamesForTypeIncludingAncestors(beanFactory, port, true, false);
            if (beans.length == 0) {
                missing.add(port.getSimpleName());
            } else if (beans.length > 1) {
                ambiguous.add(port.getSimpleName() + " " + Arrays.toString(beans));
            }
        }
        if (!ambiguous.isEmpty()) {
            throw new IllegalStateException("More than one storage backend: several beans for "
                    + String.join(", ", ambiguous) + ". An application runs on exactly one. Keep the backend "
                    + "module its data was written with and remove the other one, or the additional beans, "
                    + "from the application.");
        }
        if (!missing.isEmpty() && missing.size() < PORTS.size()) {
            throw new IllegalStateException("Incomplete storage backend: no bean for " + String.join(", ", missing)
                    + ". The application has beans for the other ports of a storage backend, so declare the missing "
                    + "ones as well. Adding a second backend module instead would leave two.");
        }
        if (!missing.isEmpty()) {
            throw new IllegalStateException("No storage backend: no bean for " + String.join(", ", missing)
                    + ". The resource store starters bring no backend along. Add the module of one storage "
                    + "backend to the dependencies of the application, for example "
                    + "resource-engine-backend-rdf4j.");
        }
    }
}
