import numpy as np


class LinearRegressionOLS:
    def fit(self, X, y):
        X = np.c_[np.ones(len(X)), np.array(X)]

        X_transposed = X.T
        gram_matrix = X_transposed @ X
        target_projection = X_transposed @ y
        inverse_gram_matrix = np.linalg.inv(gram_matrix)
        coefficients = inverse_gram_matrix @ target_projection
        self.intercept = coefficients[0]
        self.coefficients = coefficients[1:]

    def predict(self, X):
        return self.intercept + np.array(X) @ self.coefficients

    def score(self, X, y):
        predictions = self.predict(X)
        return 1 - np.sum((y - predictions) ** 2) / np.sum((y - y.mean()) ** 2)
